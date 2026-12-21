"""Local-only phase 6 acceptance. Advance deadlines only on the fictional rows we create."""
import subprocess
import sys
import time
from verify_approval import db, deny
from verify_workflow import (APP, request, current, operation, snapshot, submit, claim, review, resubmit)


def card(user, app):
    page = 1
    while True:
        data = request(user, APP + 'inbox?page=' + str(page))['data']
        for item in data['items']:
            if item['app_id'] == app:
                return item
        if not data['hasMore']:
            return None
        page += 1


def scan():
    # Trigger the real registered Quartz job, then wait for its completion log.
    job = "job_name='approvalReminder' AND method_name='scan'"
    job_id = int(db('SELECT job_id FROM sys_job WHERE ' + job))
    last = int(db('SELECT IFNULL(MAX(job_log_id),0) FROM sys_job_log WHERE ' + job))
    request('admin', 'monitor/job/run', data={'jobId': job_id})
    for _ in range(60):
        state = db(f"SELECT status FROM sys_job_log WHERE {job} AND job_log_id>{last} ORDER BY job_log_id LIMIT 1")
        if state:
            assert state == '0', state
            return
        time.sleep(.2)
    raise AssertionError('Quartz did not record a scan')


def advance(i):
    db(f"""UPDATE bdap_inbox SET due_at=NOW(3)-INTERVAL 1 SECOND,next_at=NOW(3)-INTERVAL 1 SECOND
           WHERE app_id={i} AND due_at IS NOT NULL AND alerted_at IS NULL""")


def finish(i, row, user='reviewer'):
    data = snapshot(row)
    for _ in range(2):
        request(user, APP + f'submit-check-form/{i}/1/2', data=data)
    assert db(f"SELECT status FROM bdap_app WHERE id={i}") == 'c'
    assert db(f"SELECT COUNT(*) FROM bdap_inbox WHERE app_id={i} AND kind='COMPLETE'") == '1'


def routing():
    key = operation()
    i = submit(1, key=key)
    assert submit(1, key=key) == i
    print('Checking assignment', i)
    assert card('admin', i) is None and card('outside', i) is None
    assert card('operator', i) is None
    users = ('reviewer', 'reviewer2', 'dispatcher')
    items = [card(u, i) for u in users]
    assert all(x['kind'] == 'REVIEW' and x['unread'] and not x['overdue'] for x in items)
    assert db(f"SELECT COUNT(*) FROM bdap_inbox WHERE app_id={i}") == '3'
    notice = items[0]['id']
    deny('reviewer2', f'inbox/{notice}/read', {}, '不可见')
    request('reviewer', APP + f'inbox/{notice}/read', data={})
    assert not card('reviewer', i)['unread'] and card('reviewer2', i)['unread']
    scan()
    assert not card('reviewer', i)['overdue']
    row = claim(i, 'dispatcher')
    assert not card('reviewer', i) and not card('reviewer2', i)
    request('dispatcher', APP + f'release/{i}', data=snapshot(row))
    assert [card(u, i)['id'] for u in users] == [x['id'] for x in items]
    row = claim(i, 'dispatcher')
    data = dict(snapshot(row), targetId=2)
    for _ in range(2):
        request('dispatcher', APP + 'reassign', data=data)
    assert not card('dispatcher', i) and not card('reviewer2', i)
    assert card('reviewer', i)['id'] == notice
    assert db(f"SELECT COUNT(DISTINCT due_at) FROM bdap_inbox WHERE app_id={i}") == '1'
    request('reviewer', APP + f'inbox/{notice}/read', data={})
    advance(i)
    scan()
    overdue = card('reviewer', i)
    assert overdue['overdue'] and overdue['unread']
    assert db(f"SELECT COUNT(alerted_at) FROM bdap_inbox WHERE app_id={i}") == '1'
    stamp = db(f"SELECT alerted_at FROM bdap_inbox WHERE id={notice}")
    if '--ui' in sys.argv:
        subprocess.run(['node','local/verify_notifications_ui.js',str(i),overdue['ref_no']], check=True, timeout=50)
    else:
        request('reviewer', APP + f'inbox/{notice}/read', data={})
    scan()
    assert not card('reviewer', i)['unread']
    assert db(f"SELECT alerted_at FROM bdap_inbox WHERE id={notice}") == stamp
    finish(i, current(i, 'reviewer', 'listProcessing'))
    assert card('admin', i)['kind'] == 'COMPLETE'
    assert all(not card(u, i) for u in users)
    deny('reviewer', f'inbox/{notice}/read', {}, '不可见')
    print(f'PASS #{i} 3 candidates, cross-user read denied, release and transfer, 1 reminder after repeated scans')


def retired():
    i = submit(1, user='reviewer')
    assert not card('reviewer', i) and card('reviewer2', i)
    finish(i, claim(i, 'reviewer2'), 'reviewer2')
    advance(i)
    scan()
    assert db(f"SELECT COUNT(alerted_at) FROM bdap_inbox WHERE app_id={i}") == '0'
    assert card('reviewer', i)['kind'] == 'COMPLETE'
    print(f'PASS #{i} applicant excluded, 0 reminders after completion')


def routes():
    i = submit(2)
    review(i, 'reviewer', 2)
    assert card('operator', i)['kind'] == 'EXECUTION'
    review(i, 'operator', 6)
    assert card('admin', i)['kind'] == 'RETURNED' and not card('operator', i)
    resubmit(i, 3)
    assert not card('admin', i) and card('operator', i)['kind'] == 'EXECUTION'
    advance(i)
    scan()
    assert db(f"SELECT COUNT(alerted_at) FROM bdap_inbox WHERE app_id={i}") == '1'
    assert card('operator', i)['overdue']
    review(i, 'operator', 5)
    assert card('admin', i)['kind'] == 'COMPLETE'
    print(f'PASS #{i} return and resubmit, only the new execution task alerted')
    i = submit(1)
    review(i, 'reviewer', 1)
    assert card('admin', i)['kind'] == 'REJECTED'
    request('admin', APP+'remove', data=snapshot(current(i)))
    advance(i)
    scan()
    assert not card('admin', i)
    assert db(f"SELECT COUNT(alerted_at) FROM bdap_inbox WHERE app_id={i}") == '0'
    print(f'PASS #{i} rejected then closed, 0 reminders after close')


def retry():
    i = submit(1)
    row = claim(i, 'reviewer')
    notice = card('reviewer', i)['id']
    trigger = 'test_reminder_' + operation().replace('-', '')
    db(f"""DELIMITER $$
CREATE TRIGGER {trigger} BEFORE UPDATE ON bdap_inbox FOR EACH ROW
BEGIN
  IF OLD.id={notice} AND NEW.alerted_at IS NOT NULL THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='injected reminder failure';
  END IF;
END$$
DELIMITER ;""")
    try:
        for n in range(1, 5):
            advance(i)
            scan()
            assert int(db(f"SELECT failures FROM bdap_inbox WHERE id={notice}")) == n
            if n < 4:
                remaining = int(db(f"SELECT TIMESTAMPDIFF(SECOND,now(3),next_at) FROM bdap_inbox WHERE id={notice}"))
                assert (60 << (n - 1)) - 10 <= remaining <= (60 << (n - 1)), remaining
        assert db(f"SELECT next_at IS NULL AND alerted_at IS NULL FROM bdap_inbox WHERE id={notice}") == '1'
        assert any(x['id'] == notice for x in request('admin', APP+'inbox/failed')['data'])
        deny('reviewer', f'inbox/{notice}/retry', {}, '管理员')
    finally:
        db(f'DROP TRIGGER {trigger}')
    request('admin', APP+f'inbox/{notice}/retry', data={})
    deny('admin', f'inbox/{notice}/retry', {}, '无需重试')
    scan()
    assert card('reviewer', i)['overdue']
    assert not any(x['id'] == notice for x in request('admin', APP+'inbox/failed')['data'])
    finish(i, row)
    print(f'PASS #{i} 4 injected failures, 1/2/4 minute backoff, manual queue, admin-only retry')


def blocked():
    from verify_approval import call
    from verify_recovery import assert_pending, wait
    i = submit(1)
    row = claim(i, 'reviewer')
    notice = card('reviewer', i)['id']
    data = snapshot(row)
    trigger = 'test_pending_' + operation().replace('-', '')
    # Reject the notification retirement and roll back the entire local approval.
    db(f"""DELIMITER $$
CREATE TRIGGER {trigger} BEFORE UPDATE ON bdap_inbox FOR EACH ROW
BEGIN
  IF OLD.id={notice} AND NEW.retired_at IS NOT NULL THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='injected retirement failure';
  END IF;
END$$
DELIMITER ;""")
    try:
        result = call('reviewer',f'submit-check-form/{i}/1/2',data)
        assert_pending(result, data['requestId'])
        assert db(f"SELECT status FROM bdap_app WHERE id={i}") == 'p'
        assert db(f"SELECT COUNT(*) FROM bdap_inbox WHERE app_id={i} AND kind='COMPLETE'") == '0'
        assert not card('reviewer', i)
        advance(i)
        scan()
        assert db(f"SELECT COUNT(alerted_at) FROM bdap_inbox WHERE app_id={i}") == '0'
    finally:
        db(f'DROP TRIGGER {trigger}')
    state = wait(data['requestId'])
    assert state['resolution']=='HISTORY_REPAIRED'
    assert db(f"SELECT COUNT(*) FROM bdap_inbox WHERE app_id={i} AND kind='COMPLETE'") == '1'
    assert card('admin', i)['kind'] == 'COMPLETE' and not card('reviewer', i)
    print(f'PASS #{i} pending reconciliation hidden, 0 stale reminders, 1 completion after history repair')


def pause():
    i = submit(1)
    claim(i, 'reviewer')
    notice = card('reviewer', i)
    assert not notice['overdue']
    request('reviewer', APP + f"inbox/{notice['id']}/read", data={})
    print(f'PAUSE #{i} claimed and read, restart normally and run --resume {i}')


def resume(i):
    # Check the original demo request and identity before advancing this row.
    row = current(i, 'reviewer', 'listProcessing')
    notice = card('reviewer', i)
    assert row['ownerId'] == 2 and row['version'] == 2 and row['bizId'] == 1
    assert not notice['unread'] and not notice['overdue']
    assert db(f"SELECT COUNT(*) FROM sys_job WHERE job_name='approvalReminder' AND status='0'") == '1'
    advance(i)
    # No manual trigger here. Only the regularly scheduled Quartz run can advance the card.
    for _ in range(75):
        notice = card('reviewer', i)
        if notice['overdue']:
            break
        time.sleep(1)
    assert notice['overdue'] and notice['unread']
    finish(i, row)
    print(f'PASS #{i} read state survived restart, one Quartz registration, automatic reminder without manual trigger')


if __name__ == '__main__':
    if '--pause' in sys.argv:
        sys.exit(pause())
    if '--resume' in sys.argv:
        sys.exit(resume(int(sys.argv[-1])))
    routing()
    retired()
    routes()
    retry()
    blocked()
    print('PASS notification scenarios')
