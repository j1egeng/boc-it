package com.bocit.bdap.service;

import com.bocit.bdap.domain.BdapApp;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.Timestamp;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Project the current assignment in the same transaction as the business change. */
@Service
public class ApprovalInbox {
    private final JdbcTemplate db;
    private final int minutes;

    public ApprovalInbox(DataSource source, @Value("${bocit.approval.reminder-minutes:1440}") int minutes) {
        this.db = new JdbcTemplate(source);
        if (minutes < 1) throw new IllegalArgumentException("Invalid reminder interval");
        this.minutes = minutes;
    }

    // Match ApprovalAccess at delivery and again at read time, including role revocation.
    private static final String AUDIENCE =
            "u.status='0' and u.del_flag='0' and d.status='0' and d.del_flag='0' and (" +
            " (a.status='c' and u.user_id=a.app_created_by) or " +
            " (d.dept_name=a.assign_group and (" +
            "   (a.status in ('r','rt') and a.task='usertask1' and u.user_id=a.app_created_by and u.dept_id=a.submitted_dep)" +
            "   or (a.status='p' and a.task in ('usertask2','usertask3','opwttask') and u.user_id<>a.app_created_by" +
            "     and (a.owner_id=u.user_id or (a.owner_id is null and a.owner is null))" +
            "     and exists(select 1 from sys_user_role ur join sys_role r on r.role_id=ur.role_id" +
            "       where ur.user_id=u.user_id and r.role_key=a.assignee and r.status='0' and r.del_flag='0'))" +
            " )))";
    static final String LIVE = "bdap_inbox n join bdap_app a on a.id=n.app_id and a.version=n.app_version" +
            " and n.task_id=coalesce(a.task_id,'END') join sys_user u on u.user_id=n.recipient" +
            " join sys_dept d on d.dept_id=u.dept_id left join bdap_recovery b on b.blocked_app=a.id ";
    static final String VISIBLE = " n.retired_at is null and b.blocked_app is null and " + AUDIENCE;
    private static final String MINE = " n.recipient=? and " + VISIBLE;

    void refresh(BdapApp app) {
        Integer id = app.getId();
        String task = app.getTaskId() == null ? "END" : app.getTaskId();
        ApprovalState state = ApprovalState.of(app);
        if (state != ApprovalState.CLOSED && state != ApprovalState.INVALID) {
            // Keep the original deadline across claim, transfer and release.
            Timestamp deadline = state == ApprovalState.COMPLETE ? null : db.queryForObject(
                    "select coalesce(min(due_at),timestampadd(minute,?,now(3))) from bdap_inbox where app_id=? and task_id=?",
                    Timestamp.class, minutes, id, task);
            db.update("insert into bdap_inbox(app_id,task_id,recipient,app_version,kind,due_at,next_at)" +
                    " select a.id,?,u.user_id,a.version,?,?,? from bdap_app a cross join sys_user u" +
                    " join sys_dept d on d.dept_id=u.dept_id where a.id=? and " + AUDIENCE +
                    " on duplicate key update app_version=a.version," +
                    " read_at=if(retired_at is null,read_at,null),retired_at=null",
                    task, state.name(), deadline, deadline, id);
        }
        db.update("update bdap_inbox set retired_at=now(3) where app_id=? and app_version<>? and retired_at is null",
                id, app.getVersion());
    }

    public Map<String,Object> list(long user, int page) {
        Map<String,Object> data = new LinkedHashMap<>();
        data.put("unread", db.queryForObject("select count(*) from " + LIVE + "where " + MINE +
                " and n.read_at is null", Integer.class, user));
        List<Map<String,Object>> rows = db.queryForList("select n.id,n.app_id,a.ref_no,n.kind,n.read_at is null as unread," +
                " n.alerted_at is not null as overdue,date_format(n.due_at,'%Y-%m-%d %H:%i') as due," +
                " date_format(coalesce(n.alerted_at,n.created_at),'%Y-%m-%d %H:%i') as issued from " + LIVE +
                " where " + MINE + " order by n.read_at is null desc,coalesce(n.alerted_at,n.created_at) desc,n.id desc" +
                " limit 11 offset ?", user, (page - 1L) * 10);
        data.put("hasMore", rows.size() > 10);
        data.put("items", rows.subList(0, Math.min(10, rows.size())));
        return data;
    }

    public int read(long user, long id) {
        return db.update("update " + LIVE + " set n.read_at=coalesce(n.read_at,now(3)) where n.id=? and " + MINE, id, user);
    }
}
