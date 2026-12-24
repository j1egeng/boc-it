package com.bocit.bdap.service;

import com.bocit.bdap.entity.dto.WorkflowInfoDto;
import com.bocit.common.exception.BusinessException;
import com.bocit.system.domain.SysUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;

import static com.bocit.bdap.service.ApprovalAccess.require;
import static com.bocit.bdap.service.ApprovalCommand.Type.*;

@Service
public class ApprovalService {
    private static final Logger LOG = LoggerFactory.getLogger(ApprovalService.class);
    private final ApprovalTransactions transactions;
    private final ApprovalWorkflow workflow;
    private final RecoveryStore recovery;
    private final ApprovalAccess access;
    private final OwnershipTestHook testHook;
    private final RecoveryMetrics metrics;

    @Autowired
    public ApprovalService(ApprovalTransactions transactions, ApprovalWorkflow workflow,
            RecoveryStore recovery, ApprovalAccess access, ObjectProvider<OwnershipTestHook> testHook,
            ObjectProvider<RecoveryMetrics> metrics) {
        this(transactions, workflow, recovery, access,
                testHook.getIfAvailable(() -> OwnershipTestHook.NOOP),
                metrics.getIfAvailable(RecoveryMetrics::new));
    }

    ApprovalService(ApprovalTransactions transactions, ApprovalWorkflow workflow,
            RecoveryStore recovery, ApprovalAccess access, OwnershipTestHook testHook) {
        this(transactions, workflow, recovery, access, testHook, new RecoveryMetrics());
    }

    ApprovalService(ApprovalTransactions transactions, ApprovalWorkflow workflow,
            RecoveryStore recovery, ApprovalAccess access, OwnershipTestHook testHook, RecoveryMetrics metrics) {
        this.transactions = transactions;
        this.workflow = workflow;
        this.recovery = recovery;
        this.access = access;
        this.testHook = testHook == null ? OwnershipTestHook.NOOP : testHook;
        this.metrics = metrics == null ? new RecoveryMetrics() : metrics;
    }

    public Integer execute(ApprovalCommand cmd) throws Exception {
        if (cmd != null && (cmd.type == CLAIM || cmd.type == RELEASE || cmd.type == REASSIGN)) {
            return executeOwnership(cmd);
        }
        ApprovalCommand.Snapshot s = cmd == null ? null : cmd.snapshot;
        require(s != null && s.requestId != null &&
                s.requestId.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"), "缺少有效操作号");
        SysUser user = access.actor();
        String digest = cmd.fingerprint(user.getUserId());

        // Fast non-locking duplicate check: return immediately without starting another engine call or polling loop.
        PreparedOperation existing = transactions.lookupExistingOperation(s.requestId, user.getUserId(), digest);
        if (existing != null) return resolvePrepared(s.requestId, existing);

        PreparedOperation prepared = transactions.prepare(cmd);
        if (prepared.kind != PreparedOperation.Kind.NEW) {
            return resolvePrepared(s.requestId, prepared);
        }

        String id = s.requestId;
        Integer committed = attempt(id, true);
        if (committed != null) return committed;

        RecoveryStore.StateView current = recovery.stateOf(id);
        if (current != null && "DONE".equals(current.state) && current.appId != null) return current.appId;
        if (current != null && "MANUAL".equals(current.state)) {
            throw new PendingApprovalException("MANUAL", id, "操作需人工核对，操作号 ");
        }
        throw new PendingApprovalException("PENDING", id, "操作已受理，正在对账，请勿重新发起。操作号 ");
    }

    private Integer resolvePrepared(String id, PreparedOperation prepared) {
        if (prepared.kind == PreparedOperation.Kind.DONE && prepared.appId != null) {
            return prepared.appId;
        }
        if ("MANUAL".equals(prepared.recoveryState)) {
            throw new PendingApprovalException("MANUAL", id, "操作需人工核对，操作号 ");
        }
        throw new PendingApprovalException("PENDING", id, "操作已受理，正在对账，请勿重新发起。操作号 ");
    }

    private Integer executeOwnership(ApprovalCommand cmd) throws Exception {
        ApprovalCommand.Snapshot s = cmd.snapshot;
        require(s != null && s.requestId != null &&
                s.requestId.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"), "缺少有效操作号");
        SysUser user = access.actor();
        String digest = cmd.fingerprint(user.getUserId());

        OwnershipSnapshot.Precheck precheck;
        try {
            precheck = transactions.precheckOwnership(cmd, user, digest);
        } catch (BusinessException ex) {
            Integer committed = transactions.findCommittedOperation(s.requestId, user.getUserId(), digest);
            if (committed != null) return committed;
            throw ex;
        }
        if (precheck.committedAppId != null) return precheck.committedAppId;

        try {
            workflow.verify(precheck.snapshot);
        } catch (Exception ex) {
            Integer committed = transactions.findCommittedOperation(s.requestId, user.getUserId(), digest);
            if (committed != null) return committed;
            throw ex;
        }

        testHook.afterVerifyBeforeCommit(cmd, precheck.snapshot);
        return transactions.commitOwnership(cmd, digest, precheck.snapshot);
    }

    void attempt(String id) {
        attempt(id, false);
    }

    private Integer attempt(String id, boolean initial) {
        int attempt = initial ? recovery.acquireInitial(id) : recovery.acquire(id);
        if (attempt == 0) return null;
        long startNs = System.nanoTime();
        String stage = "LOAD";
        try {
            ApprovalIntent intent = recovery.load(id, attempt);
            require(id.equals(intent.request.getRequestId()) && id.equals(intent.command.snapshot.requestId)
                    && intent.request.getFingerprint().equals(intent.command.fingerprint(intent.actorId)),
                    "操作内容不匹配");
            stage = "ENGINE";
            WorkflowInfoDto receipt = workflow.deliver(intent, attempt);
            stage = "LOCAL_COMMIT";
            int appId = transactions.commit(intent, attempt, receipt);
            long durationMs = (System.nanoTime() - startNs) / 1_000_000L;
            metrics.recordProcessed(durationMs, true);
            LOG.info("Recovery attempt request={} attempt={} thread={} outcome=DONE app={} durationMs={}",
                    id, attempt, Thread.currentThread().getName(), appId, durationMs);
            return appId;
        } catch (Exception ex) {
            long durationMs = (System.nanoTime() - startNs) / 1_000_000L;
            metrics.recordProcessed(durationMs, false);
            boolean permanent = ex instanceof BusinessException || ex instanceof HttpClientErrorException;
            String reason = stage + (ex instanceof HttpClientErrorException
                    ? "_" + ((HttpClientErrorException) ex).getRawStatusCode() : "");
            LOG.warn("Recovery attempt request={} attempt={} thread={} outcome=FAILED reason={} ex={} durationMs={}",
                    id, attempt, Thread.currentThread().getName(), reason, ex.getClass().getSimpleName(), durationMs);
            recovery.failed(id, attempt, reason, permanent);
            return null;
        }
    }
}
