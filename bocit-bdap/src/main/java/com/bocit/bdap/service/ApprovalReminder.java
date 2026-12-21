package com.bocit.bdap.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.util.List;
import java.util.Map;

import static com.bocit.bdap.service.ApprovalInbox.LIVE;
import static com.bocit.bdap.service.ApprovalInbox.VISIBLE;

/** Invoked by the existing Quartz sys_job dispatcher. Each card is independent. */
@Component("approvalReminder")
@Profile("local")
public class ApprovalReminder {
    private static final Logger LOG = LoggerFactory.getLogger(ApprovalReminder.class);
    private static final String DUE = " n.next_at<=now(3) and n.due_at<=now(3) and n.alerted_at is null" +
            " and n.failures<4 and " + VISIBLE;
    private final JdbcTemplate db;

    public ApprovalReminder(DataSource source) {
        db = new JdbcTemplate(source);
    }

    public void scan() {
        List<Long> ids = db.queryForList("select n.id from " + LIVE + " where " + DUE +
                " order by n.next_at,n.id limit 100", Long.class);
        for (Long id : ids) {
            try {
                // Recheck the live task and owner at write time, not just at scan time.
                db.update("update " + LIVE + " set n.alerted_at=now(3),n.read_at=null,n.next_at=null," +
                        " n.last_error=null where n.id=? and " + DUE, id);
            } catch (RuntimeException failure) {
                LOG.warn("Could not remind inbox item {}", id, failure);
                db.update("update bdap_inbox set next_at=if(failures>=3,null,timestampadd(minute,1 << failures,now(3)))," +
                        " failures=failures+1,last_error=? where id=? and retired_at is null and alerted_at is null" +
                        " and next_at<=now(3) and failures<4", failure.getClass().getSimpleName(), id);
            }
        }
    }

    public List<Map<String,Object>> failed() {
        return db.queryForList("select n.id,n.app_id,n.task_id,n.failures,n.last_error from " + LIVE +
                " where n.failures>=4 and " + VISIBLE + " order by n.id limit 100");
    }

    public boolean retry(long id) {
        return db.update("update " + LIVE + " set n.failures=0,n.next_at=now(3),n.last_error=null" +
                " where n.id=? and n.failures>=4 and n.alerted_at is null and " + VISIBLE, id) == 1;
    }
}
