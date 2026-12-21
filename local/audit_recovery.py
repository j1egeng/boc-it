"""Read-only audit of a contiguous range of finished phase-5 applications, in the demo only."""
import argparse
from run import sql


def audit(first, last):
    assert 0 < first <= last
    def balances(name, query):
        row = sql(query.format(first=first, last=last), 'bocit_local').split()
        numbers = list(map(int, row))
        print(name, *numbers)
        return numbers

    total, completed, closed, incomplete = balances('Applications / completed / closed / invalid terminal fields',
        """SELECT COUNT(*),SUM(status='c'),SUM(status='x'),
          SUM(finished_time IS NULL OR task_id IS NOT NULL OR owner_id IS NOT NULL)
          FROM bdap_app WHERE id BETWEEN {first} AND {last}""")
    assert total == last-first+1 == completed+closed and incomplete==0
    jobs, matching, pending = balances('Operations / matching receipts and finished tasks / pending or uncleared',
        """SELECT COUNT(*), COUNT(h.ID_), SUM(r.state<>'DONE' OR r.payload IS NOT NULL OR r.blocked_app IS NOT NULL)
          FROM bdap_recovery r
          JOIN bdap_app a ON a.id=r.app_id
          LEFT JOIN bdap_operation o ON o.request_id=r.request_id AND o.app_id=a.id
          LEFT JOIN bocit_workflow.wf_operation w ON w.request_id=o.request_id AND w.fingerprint=o.fingerprint
            AND w.phase='COMPLETE' AND w.instance_id=r.execution_id AND w.instance_id=a.execution_id
            AND w.task_id=r.task_id
          LEFT JOIN bocit_workflow.ACT_HI_TASKINST h ON h.ID_=w.task_id AND h.PROC_INST_ID_=a.execution_id
            AND h.END_TIME_ IS NOT NULL
          WHERE a.id BETWEEN {first} AND {last}""")
    assert jobs==matching and pending==0
    tasks, unique_receipts, live = balances('Historical tasks / distinct completed task receipts / active tasks',
        """SELECT (SELECT COUNT(*) FROM bdap_app a JOIN bocit_workflow.ACT_HI_TASKINST h
             ON a.execution_id=h.PROC_INST_ID_ WHERE a.id BETWEEN {first} AND {last}),
           (SELECT COUNT(DISTINCT w.task_id) FROM bdap_app a JOIN bocit_workflow.wf_operation w
             ON a.execution_id=w.instance_id WHERE w.phase='COMPLETE' AND a.id BETWEEN {first} AND {last}),
           (SELECT COUNT(*) FROM bdap_app a JOIN bocit_workflow.ACT_RU_TASK t
             ON t.PROC_INST_ID_=a.execution_id WHERE a.id BETWEEN {first} AND {last})""")
    assert tasks==unique_receipts==jobs and live==0
    starts, instances = balances('Start receipts / distinct instances',
        """SELECT COUNT(*), COUNT(DISTINCT w.instance_id) FROM bdap_app a JOIN bocit_workflow.wf_operation w
             ON a.execution_id=w.instance_id WHERE w.phase='START' AND a.id BETWEEN {first} AND {last}""")
    assert starts==instances==total
    mismatches, = balances('Applications with inconsistent comment counts',
        """SELECT COUNT(*) FROM bdap_app a WHERE a.id BETWEEN {first} AND {last} AND
           (SELECT COUNT(*) FROM bdap_operation o WHERE o.app_id=a.id AND o.action NOT IN ('CLAIM','RELEASE','CLOSE'))
           <> (SELECT COUNT(*) FROM bdap_comment c WHERE c.app_id=a.id)""")
    assert mismatches==0
    print('PASS local cross-service audit')


if __name__=='__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('first', type=int)
    parser.add_argument('last', type=int)
    args = parser.parse_args()
    audit(args.first, args.last)
