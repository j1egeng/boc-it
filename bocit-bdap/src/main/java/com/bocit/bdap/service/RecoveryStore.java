package com.bocit.bdap.service;

import com.bocit.bdap.entity.dto.WorkflowInfoDto;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.io.IOException;
import java.util.List;
import java.util.Map;

import static com.bocit.bdap.service.ApprovalAccess.require;

/** A durable per-application fence and a leased work queue in the business database. */
@Repository
public class RecoveryStore {
    private static final Logger LOG = LoggerFactory.getLogger(RecoveryStore.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String DUE = "state in ('PENDING','RETRY','RUNNING') and due_at<=now(3)";
    private static final String SUMMARY = "select request_id,actor_id,app_id,execution_id,task_id,state," +
            "attempts,retries,last_error,resolution,updated_at from bdap_recovery ";
    private final JdbcTemplate db;
    private final RecoveryMetrics metrics;
    private final int leaseSeconds;

    @Autowired
    public RecoveryStore(DataSource source, RecoveryMetrics metrics,
            @Value("${bocit.recovery.lease-seconds:75}") int leaseSeconds) {
        if (leaseSeconds < 1) throw new IllegalArgumentException("Invalid recovery lease seconds: " + leaseSeconds);
        this.db = new JdbcTemplate(source);
        this.metrics = metrics == null ? new RecoveryMetrics() : metrics;
        this.leaseSeconds = leaseSeconds;
    }

    RecoveryStore(DataSource source) {
        this(source, new RecoveryMetrics(), 75);
    }

    static final class StateView {
        final String state;
        final Integer appId;

        StateView(String state, Integer appId) {
            this.state = state;
            this.appId = appId;
        }
    }

    void enqueue(ApprovalIntent intent) throws IOException {
        ApprovalCommand.Snapshot s = intent.command.snapshot;
        // Brief 2-second grace window lets the owning HTTP thread acquire the initial attempt
        // without racing the 1-second background worker, while still recovering promptly on crash.
        db.update("insert into bdap_recovery(request_id,actor_id,app_id,blocked_app,execution_id,task_id,state,due_at,payload)" +
                " values(?,?,?,?,?,?,'PENDING',timestampadd(second,2,now(3)),?)", s.requestId, intent.actorId, s.appId, s.appId,
                intent.request.getExecutionId(), s.taskId, JSON.writeValueAsString(intent));
        event(s.requestId, 0, "ACCEPTED");
    }

    void checkAvailableReadOnly(int id) {
        require(!db.queryForList("select id from bdap_app where id=?", Integer.class, id).isEmpty(),
                "任务已变更，请刷新后重试");
        require(db.queryForList("select request_id from bdap_recovery where blocked_app=?", String.class, id).isEmpty(),
                "任务已变更或正在对账，请稍后刷新");
    }

    void lockAvailable(int id) {
        require(!db.queryForList("select id from bdap_app where id=? for update", Integer.class, id).isEmpty(),
                "任务已变更，请刷新后重试");
        require(db.queryForList("select request_id from bdap_recovery where blocked_app=?", String.class, id).isEmpty(),
                "任务已变更或正在对账，请稍后刷新");
    }

    boolean exists(String id) {
        return !db.queryForList("select request_id from bdap_recovery where request_id=?", String.class, id).isEmpty();
    }

    StateView stateOf(String id) {
        List<StateView> rows = db.query(
                "select state, app_id from bdap_recovery where request_id=?",
                (rs, rowNum) -> {
                    Object raw = rs.getObject("app_id");
                    return new StateView(rs.getString("state"), raw == null ? null : ((Number) raw).intValue());
                }, id);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public List<Map<String,Object>> manual() {
        return db.queryForList(SUMMARY + "where state='MANUAL' order by updated_at limit 100");
    }

    public Map<String,Object> status(String id) {
        List<Map<String,Object>> rows = db.queryForList(SUMMARY + "where request_id=?", id);
        return rows.isEmpty() ? null : rows.get(0);
    }

    List<String> due() {
        return due(20);
    }

    List<String> due(int limit) {
        return db.queryForList("select request_id from bdap_recovery where " + DUE +
                " order by due_at limit ?", String.class, Math.max(1, limit));
    }

    public long oldestDueWaitMs() {
        Long wait = db.queryForObject(
                "select coalesce(greatest(0, timestampdiff(microsecond, min(due_at), now(3)) div 1000), 0) " +
                "from bdap_recovery where " + DUE, Long.class);
        return wait == null ? 0L : wait;
    }

    @Transactional
    public int acquireInitial(String id) {
        int rows = db.update("update bdap_recovery set state='RUNNING',attempts=attempts+1," +
                "due_at=timestampadd(second,?,now(3)) where request_id=? and state='PENDING'", leaseSeconds, id);
        if (rows == 0) {
            metrics.recordAcquire(false);
            LOG.info("Recovery acquire conflict request={} initial=true", id);
            return 0;
        }
        metrics.recordAcquire(true);
        int attempt = db.queryForObject("select attempts from bdap_recovery where request_id=?", Integer.class, id);
        event(id, attempt, "RUNNING");
        return attempt;
    }

    @Transactional
    public int acquire(String id) {
        // attempts is monotonic, even across manual requeues. Fence a late worker by this value.
        int rows = db.update("update bdap_recovery set state='RUNNING',attempts=attempts+1," +
                "due_at=timestampadd(second,?,now(3)) where request_id=? and " + DUE, leaseSeconds, id);
        if (rows == 0) {
            metrics.recordAcquire(false);
            LOG.info("Recovery acquire conflict request={} initial=false", id);
            return 0;
        }
        metrics.recordAcquire(true);
        int attempt = db.queryForObject("select attempts from bdap_recovery where request_id=?", Integer.class, id);
        event(id, attempt, "RUNNING");
        return attempt;
    }

    ApprovalIntent load(String id, int attempt) throws IOException {
        String payload = db.queryForObject("select payload from bdap_recovery where request_id=? " +
                "and state='RUNNING' and attempts=?", String.class, id, attempt);
        return JSON.readValue(payload, ApprovalIntent.class);
    }

    void event(String id, int attempt, String event) {
        db.update("insert into bdap_recovery_event(request_id,attempt,event_type) values(?,?,?)", id, attempt, event);
    }

    void complete(String id, int attempt, int appId, WorkflowInfoDto receipt, String resolution) {
        require(db.update("update bdap_recovery set state='DONE',blocked_app=null,payload=null,app_id=?," +
                "execution_id=?,task_id=?,resolution=?,last_error=null where request_id=? and state='RUNNING' and attempts=?",
                appId, receipt.getExecutionId(), receipt.getSourceTaskId(), resolution, id, attempt) == 1, "恢复任务已被接管");
        event(id, attempt, resolution);
    }

    @Transactional
    public void failed(String id, int attempt, String reason, boolean permanent) {
        int rows = db.update("update bdap_recovery set state=if(? or retries>=3,'MANUAL','RETRY')," +
                "last_error=?,due_at=timestampadd(second,2 << retries,now(3)),retries=retries+1 " +
                "where request_id=? and state='RUNNING' and attempts=?", permanent, reason, id, attempt);
        if (rows == 1) {
            String next = String.valueOf(status(id).get("state"));
            event(id, attempt, next + "_" + reason);
            if ("MANUAL".equals(next)) {
                metrics.recordManualEscalated();
                LOG.warn("Recovery escalated to MANUAL request={} attempt={} reason={}", id, attempt, reason);
            }
        }
    }

    @Transactional
    public void requeue(String id) {
        require(db.update("update bdap_recovery set state='RETRY',retries=0,due_at=now(3) " +
                "where request_id=? and state='MANUAL'", id) == 1, "仅可重新核对待人工处理的操作");
        metrics.recordManualRequeue();
        LOG.info("Recovery admin requeue request={}", id);
        event(id, ((Number) status(id).get("attempts")).intValue(), "ADMIN_REQUEUE");
    }
}
