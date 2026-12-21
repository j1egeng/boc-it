"""Read-only reconciliation of a contiguous range of finished local notification test cases."""
import argparse
from audit_recovery import audit
from run import sql


def notifications(first, last):
    audit(first, last)
    def counts(query):
        return tuple(map(int, sql(query.format(first=first, last=last), 'bocit_local').split()))

    total, distinct, alerts, active, failed = counts("""
        SELECT COUNT(*),COUNT(DISTINCT app_id,task_id,recipient),COUNT(alerted_at),
          SUM(retired_at IS NULL AND kind<>'COMPLETE'),SUM(retired_at IS NULL AND failures>=4)
        FROM bdap_inbox WHERE app_id BETWEEN {first} AND {last}""")
    print('Cards / distinct deliveries / reminders / remaining actionable / failed',
          total, distinct, alerts, active, failed)
    assert total == distinct and active == failed == 0
    done, closed, notified, mismatch = counts("""
        SELECT SUM(a.status='c'), SUM(a.status='x'), COUNT(n.id),
          SUM(CASE WHEN a.status='c' THEN n.id IS NULL OR n.recipient<>a.app_created_by OR n.alerted_at IS NOT NULL
                   OR n.due_at IS NOT NULL OR n.retired_at IS NOT NULL ELSE n.id IS NOT NULL END)
        FROM bdap_app a LEFT JOIN bdap_inbox n ON n.app_id=a.id AND n.kind='COMPLETE'
        WHERE a.id BETWEEN {first} AND {last}""")
    print('Completed / closed / completion cards / mismatches', done, closed, notified, mismatch)
    assert done == notified and done + closed == last - first + 1 and mismatch == 0
    stale, = counts("""
        SELECT COUNT(*) FROM bdap_inbox n JOIN bdap_app a ON a.id=n.app_id
        WHERE n.app_id BETWEEN {first} AND {last} AND
          (n.alerted_at<n.due_at OR n.alerted_at>n.retired_at OR
           (n.kind<>'COMPLETE' AND NOT EXISTS (
             SELECT 1 FROM bocit_workflow.ACT_HI_TASKINST h WHERE h.PROC_INST_ID_=a.execution_id AND h.ID_=n.task_id)))""")
    print('Early or post-retirement alerts or untraceable tasks', stale)
    assert stale == 0
    print('PASS notification audit')


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('first', type=int)
    parser.add_argument('last', type=int)
    args = parser.parse_args()
    notifications(args.first, args.last)
