"""Loopback-only integration tests. The relay never logs the workflow token or request bodies."""
from collections import Counter
from contextlib import contextmanager
from http.client import HTTPConnection
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import sys
import threading
import time

import run as local
from verify_approval import call, deny, evidence, db
from verify_workflow import (APP, BASE, claim, current, form, history, operation, request,
                             review, rows, sessions, snapshot, submit)

faults = {}
counts = Counter()


class Relay(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def do_POST(self):
        if not self.path.startswith('/boc-core/workflow/'):
            return self.send_error(404)
        body = self.rfile.read(int(self.headers['Content-Length']))
        key = json.loads(body).get('requestId'), self.path.rsplit('/', 1)[1]
        counts[key] += 1
        mode = faults.get(key)
        if mode in ('once', 'always'):
            if mode == 'once':
                del faults[key]
            return self.send_error(503)
        server = HTTPConnection('127.0.0.1', 18083, timeout=15)
        try:
            server.request('POST', self.path, body, headers={
                'Content-Type':'application/json', 'X-Local-Workflow':self.headers.get('X-Local-Workflow','')})
            response = server.getresponse()
            result = response.read()
        finally:
            server.close()
        if mode == 'timeout' and response.status == 200:
            del faults[key]
            # Engine committed. Withhold the response beyond the 1.8 second test read timeout.
            time.sleep(2.5)
            return
        self.send_response(response.status)
        self.send_header('Content-Type','application/json')
        self.send_header('Content-Length',str(len(result)))
        self.end_headers()
        self.wfile.write(result)


@contextmanager
def relay():
    with ThreadingHTTPServer(('127.0.0.1',18085), Relay) as server:
        thread = threading.Thread(target=server.serve_forever,daemon=True)
        thread.start()
        try:
            yield
        finally:
            server.shutdown()
            thread.join()


def status(key):
    return request('admin', APP+'recovery/'+key)['data']


def wait(key, expected='DONE', seconds=30):
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        state = status(key)
        if state['state'] == expected:
            return state
        time.sleep(.3)
    raise AssertionError((key, state))


def events(key):
    return db(f"SELECT event_type FROM bdap_recovery_event WHERE request_id='{key}' ORDER BY id").split()


def assert_pending(reply, key):
    assert reply['code'] != 0 and key in reply['msg'] and '正在对账' in reply['msg'], reply
    assert reply['state']=='PENDING' and reply['requestId']==key, reply


def check_done(i, key, resolution, attempts=2):
    row = wait(key)
    assert row['attempts'] == attempts and row['resolution'] == resolution and row['app_id'] == i, row
    assert db(f"SELECT COUNT(*) FROM bocit_workflow.wf_operation WHERE request_id='{key}' AND phase='COMPLETE' "
              f"AND instance_id='{row['execution_id']}' AND task_id='{row['task_id']}'") == '1'
    assert db(f"SELECT COUNT(*) FROM bdap_recovery WHERE request_id='{key}' AND payload IS NULL AND blocked_app IS NULL") == '1'
    print(f"#{i} {attempts} attempts:", ' '.join(events(key)), flush=True)


def lost_start():
    key = operation()
    faults[key,'startInstanceByKey'] = 'timeout'
    response = call('admin', 'add', dict(bizId=1,formId=1,requestId=key), files=form())
    assert_pending(response,key)
    i = wait(key)['app_id']
    assert submit(1,key=key) == i
    assert counts[key,'startInstanceByKey'] == 1 and 'HISTORY_STARTED' in events(key)
    check_done(i,key,'DELIVERED')
    assert evidence(i) == (1,'p',0,1,1,2,2,1,1)
    return i


def lost_completion(i):
    row = claim(i,'reviewer')
    data = {**snapshot(row), '3':'同意'}
    key = data['requestId']
    path = f'submit-check-form/{i}/1/2'
    faults[key,'completeTask'] = 'timeout'
    assert_pending(call('reviewer',path,data),key)
    assert evidence(i) == (2,'p',2,2,1,2,2,0,0)
    deny('reviewer', f'release/{i}', snapshot(row), '对账')
    check_done(i,key,'HISTORY_REPAIRED')
    assert call('reviewer',path,data)['code'] == 0
    assert counts[key,'completeTask'] == 1
    assert evidence(i) == (3,'c',0,3,2,3,2,0,0)
    history(i,'02')


def remote_failure():
    i, other = submit(1), submit(1)
    bad = snapshot(claim(i, 'reviewer'))
    good = snapshot(claim(other, 'reviewer'))
    key = bad['requestId']
    faults[key,'completeTask'] = 'once'
    result = call('reviewer','processAll',json=[bad,good])
    assert [r['state'] for r in result['items']] == ['PENDING','DONE'], result
    assert evidence(i) == (2,'p',2,2,1,2,2,1,1)
    check_done(i,key,'DELIVERED')
    assert counts[key,'completeTask'] == 2 and events(key).count('HISTORY_NOT_APPLIED') == 2
    assert call('reviewer','processAll',json=[bad,good])['code']==0
    assert evidence(i) == evidence(other) == (3,'c',0,3,2,2,2,0,0)
    print('PASS mixed batch PENDING/DONE, isolated 503, replay safe')


def local_failure():
    i = submit(3)
    data = {**snapshot(claim(i,'lead')), '4':'主管同意'}
    key = data['requestId']
    trigger = 'test_commit_' + key.replace('-', '')
    # A real database rejection late in the transaction, scoped to this random request.
    db(f"""DELIMITER $$
CREATE TRIGGER {trigger} BEFORE UPDATE ON bdap_operation FOR EACH ROW
BEGIN
  IF OLD.request_id='{key}' AND NEW.app_id IS NOT NULL THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='isolated recovery test';
  END IF;
END$$
DELIMITER ;""")
    try:
        result = call('lead', f'submit-check-form/{i}/1/2',data)
        assert_pending(result,key)
        assert evidence(i) == (2,'p',41,2,1,2,3,1,0)
        assert 'RETRY_LOCAL_COMMIT' in events(key)
    finally:
        db(f'DROP TRIGGER {trigger}')
    check_done(i,key,'HISTORY_REPAIRED')
    assert counts[key,'completeTask'] == 1
    assert evidence(i) == (3,'p',0,3,2,3,3,1,1)
    assert current(i)['assignee'] == 'checker'
    review(i,'reviewer',2)
    review(i,'operator',5)
    history(i,'0225')


def manual():
    i = submit(1)
    row = claim(i,'reviewer')
    data = {**snapshot(row), '3':'批准'}
    key = data['requestId']
    faults[key,'completeTask'] = 'always'
    path = f'submit-check-form/{i}/1/2'
    assert_pending(call('reviewer',path,data),key)
    state = wait(key,'MANUAL',40)
    assert state['attempts']==4 and counts[key,'completeTask']==4
    assert evidence(i)==(2,'p',2,2,1,2,2,1,1)
    assert any(job['request_id']==key for job in request('admin',APP+'recovery/manual')['data'])
    deny('reviewer',f'recovery/{key}/retry',{},'管理员')
    deny('reviewer',path,data,'人工')
    deny('reviewer',path,{**data,'requestId':operation()},'对账')
    assert sessions['reviewer2'].get(BASE+APP+'recovery/'+key,timeout=10).json()['code'] != 0
    del faults[key,'completeTask']
    request('admin',APP+f'recovery/{key}/retry',data={})
    check_done(i,key,'DELIVERED',5)
    assert 'ADMIN_REQUEUE' in events(key) and counts[key,'completeTask']==5
    assert evidence(i)==(3,'c',0,3,2,3,2,0,0)
    print('PASS retry limit, manual queue, owner visibility, admin requeue')


def pause_for_restart():
    i = submit(1)
    review(i, 'reviewer', 1)
    data = snapshot(current(i))
    key = data['requestId']
    faults[key, 'completeTask'] = 'timeout'
    assert_pending(call('admin','remove',data),key)
    # Delay only this test's next attempt to provide a deterministic restart window.
    db(f"UPDATE bdap_recovery SET due_at=timestampadd(minute,10,now()) "
       f"WHERE request_id='{key}' AND state='RETRY'")
    assert evidence(i)[1]=='r' and evidence(i)[-2:]==(0,0)
    print(f'PAUSE #{i} engine closed, business still rejected, request {key}',flush=True)
    print(f'After restarting the demo normally, run python local/verify_recovery.py --resume {i}')


def resume(i):
    key = db(f"SELECT r.request_id FROM bdap_recovery r JOIN bdap_operation o USING(request_id) "
             f"WHERE r.app_id={i} AND o.action='CLOSE' AND r.state='RETRY'")
    assert len(key)==36 and 'RETRY_ENGINE' in events(key)
    db(f"UPDATE bdap_recovery SET due_at=now(3) WHERE request_id='{key}' AND state='RETRY'")
    check_done(i,key,'HISTORY_REPAIRED')
    assert evidence(i)[1]=='x' and evidence(i)[-2:]==(0,0)
    history(i,'01')
    print('PASS restart, applicant close repaired without new task')


def ui():
    import subprocess
    i = submit(1)
    row = claim(i, 'reviewer')
    key = operation()
    faults[key,'completeTask'] = 'timeout'
    subprocess.run(['node', 'local/verify_recovery_ui.js', str(i), key, row['taskId'], str(row['version'])],
                   timeout=45, check=True)
    check_done(i, key, 'HISTORY_REPAIRED')
    assert evidence(i)==(3,'c',0,3,2,3,2,0,0)


def run():
    assert local.listening(8082) and local.listening(18083)
    for user in ('admin','reviewer','reviewer2','lead','operator'):
        rows(user, 'listPending')
    if '--resume' in sys.argv:
        return resume(int(sys.argv[-1]))
    with relay():
        if '--ui' in sys.argv:
            return ui()
        if '--pause' in sys.argv:
            return pause_for_restart()
        lost_completion(lost_start())
        remote_failure()
        local_failure()
        manual()
    print('PASS recovery scenarios')


if __name__ == '__main__':
    run()
