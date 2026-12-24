"""Batch B2 (bounded recovery executor, slow-task isolation, 100-item saturation & restart,
and dual-worker lease takeover for START/COMPLETE) loopback verification harness.

Runs against the isolated local demo with fictional data only.
Never fakes attempts, receipts, or completion results.
"""
import argparse
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from contextlib import contextmanager
from http.client import HTTPConnection
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import math
from pathlib import Path
import statistics
import sys
import threading
import time

import run as local
from verify_approval import call, db, evidence
from verify_recovery import assert_pending, check_done, events, status as recovery_status, wait
from verify_workflow import APP, claim, current, history, operation, request, rows, snapshot, submit

LOCK = threading.Lock()
COUNTS_REQ = Counter()
RULES = {}       # (requestId, op) -> rule dict
GLOBAL_DELAY = {'completeTask': 0.0}
CALL_LOG = []


def set_rule(req_id, op, rule):
    with LOCK:
        RULES[(req_id, op)] = rule


def del_rule(req_id, op):
    with LOCK:
        RULES.pop((req_id, op), None)


def clear_rules():
    with LOCK:
        RULES.clear()
        GLOBAL_DELAY['completeTask'] = 0.0


class B2RelayHandler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def do_POST(self):
        if not self.path.startswith('/boc-core/workflow/'):
            return self.send_error(404)
        body = self.rfile.read(int(self.headers['Content-Length']))
        payload = json.loads(body)
        op = self.path.rsplit('/', 1)[1]
        req_id = payload.get('requestId')

        rule = None
        delay = 0.0
        with LOCK:
            if req_id:
                COUNTS_REQ[(req_id, op)] += 1
                seq = COUNTS_REQ[(req_id, op)]
            else:
                seq = 0
            if req_id and (req_id, op) in RULES:
                r = RULES[(req_id, op)]
                if isinstance(r, list):
                    if r:
                        rule = r.pop(0)
                        if not r:
                            del RULES[(req_id, op)]
                else:
                    rule = r
                    if rule.get('once'):
                        del RULES[(req_id, op)]
            delay = GLOBAL_DELAY.get(op, 0.0)

        if rule and rule['mode'] == '503':
            return self.send_error(503)

        if rule and rule['mode'] == 'hold_before_forward':
            if 'entered' in rule:
                rule['entered'].set()
            rule['release'].wait(timeout=rule.get('timeout', 20.0))

        if rule and rule['mode'] == 'barrier_before_forward':
            if 'entered' in rule:
                rule['entered'].set()
            try:
                rule['barrier'].wait(timeout=rule.get('timeout', 15.0))
            except threading.BrokenBarrierError:
                pass

        if rule and rule['mode'] == 'sleep_before_forward':
            if 'entered' in rule:
                rule['entered'].set()
            time.sleep(rule.get('sleep', 5.0))
            if 'done_sleep' in rule:
                rule['done_sleep'].set()
        elif delay > 0:
            time.sleep(delay)

        server = HTTPConnection('127.0.0.1', 18083, timeout=15)
        try:
            server.request('POST', self.path, body, headers={
                'Content-Type': 'application/json',
                'X-Local-Workflow': self.headers.get('X-Local-Workflow', ''),
            })
            response = server.getresponse()
            result = response.read()
        finally:
            server.close()

        if req_id:
            with LOCK:
                CALL_LOG.append({
                    'ts_ms': round(time.time() * 1000, 2),
                    'request_id': req_id,
                    'op': op,
                    'seq': seq,
                    'status': response.status,
                })

        self.send_response(response.status)
        self.send_header('Content-Type', 'application/json')
        self.send_header('Content-Length', str(len(result)))
        self.end_headers()
        self.wfile.write(result)


@contextmanager
def relay():
    srv = ThreadingHTTPServer(('127.0.0.1', 18085), B2RelayHandler)
    thread = threading.Thread(target=srv.serve_forever, daemon=True)
    thread.start()
    try:
        yield
    finally:
        clear_rules()
        srv.shutdown()
        srv.server_close()
        thread.join(timeout=5)


def login_all():
    for user in ('admin', 'reviewer', 'reviewer2', 'dispatcher', 'lead', 'operator'):
        rows(user, 'listPending')


def percentile(values, p):
    s = sorted(values)
    idx = max(0, math.ceil(p * len(s)) - 1)
    return round(s[idx], 2)


def prepare_retry_batch(count):
    """Create `count` fictional claimed apps and inject one initial 503 so all enter RETRY with paused due_at."""
    items = []

    def make_one(idx):
        app_id = submit(1)
        claimed = claim(app_id, 'reviewer')
        data = {**snapshot(claimed), '3': f'B2-{idx}'}
        key = data['requestId']
        set_rule(key, 'completeTask', {'mode': '503', 'once': True})
        resp = call('reviewer', f'submit-check-form/{app_id}/1/2', data)
        assert_pending(resp, key)
        # Hold due_at in the future until the full batch is prepared so all items become due together.
        db(f"UPDATE bdap_recovery SET due_at=timestampadd(minute,10,now(3)) "
           f"WHERE request_id='{key}' AND state='RETRY'")
        return {'idx': idx, 'app_id': app_id, 'request_id': key}

    # Prepare sequentially or with 4 workers for speed (sessions are thread-safe via call()).
    with ThreadPoolExecutor(4) as pool:
        items = list(pool.map(make_one, range(count)))
    items.sort(key=lambda x: x['app_id'])
    return items


def run_b2_1(baseline=False, slow_seconds=5.0):
    """B2-1: 20 due items simultaneously; item #0 blocks 5s in engine, items #1..#19 are normal."""
    items = prepare_retry_batch(20)
    slow = items[0]
    normals = items[1:]

    slow_entered = threading.Event()
    slow_release = threading.Event()
    set_rule(slow['request_id'], 'completeTask', {
        'mode': 'hold_before_forward',
        'once': True,
        'entered': slow_entered,
        'release': slow_release,
        'timeout': slow_seconds + 10.0,
    })

    # Release all 20 simultaneously, with slow item 100ms earlier so it is strictly first in ORDER BY due_at.
    normal_keys = ",".join(f"'{it['request_id']}'" for it in normals)
    t_start = time.perf_counter()
    db(f"UPDATE bdap_recovery SET due_at=timestampadd(microsecond,-200000,now(3)) WHERE request_id='{slow['request_id']}'; "
       f"UPDATE bdap_recovery SET due_at=timestampadd(microsecond,-100000,now(3)) WHERE request_id IN ({normal_keys});")

    done_times = {}
    slow_released_at = None
    completed_before_slow_release = 0

    try:
        assert slow_entered.wait(timeout=10.0), 'Slow item did not enter engine completeTask'
        hold_start = time.perf_counter()

        # Poll DB completion timestamps while slow item is held for slow_seconds.
        all_keys = ",".join(f"'{it['request_id']}'" for it in items)
        while time.perf_counter() - hold_start < slow_seconds:
            done_rows = db(
                f"SELECT request_id FROM bdap_recovery WHERE request_id IN ({all_keys}) AND state='DONE'"
            ).splitlines()
            now_t = time.perf_counter()
            for rk in done_rows:
                rk = rk.strip()
                if rk and rk not in done_times:
                    done_times[rk] = round((now_t - t_start) * 1000, 2)
            time.sleep(0.1)

        completed_before_slow_release = sum(1 for it in normals if it['request_id'] in done_times)
        slow_released_at = round((time.perf_counter() - t_start) * 1000, 2)
        slow_release.set()

        # Wait for all 20 to reach DONE.
        deadline = time.perf_counter() + 40.0
        while len(done_times) < 20 and time.perf_counter() < deadline:
            done_rows = db(
                f"SELECT request_id FROM bdap_recovery WHERE request_id IN ({all_keys}) AND state='DONE'"
            ).splitlines()
            now_t = time.perf_counter()
            for rk in done_rows:
                rk = rk.strip()
                if rk and rk not in done_times:
                    done_times[rk] = round((now_t - t_start) * 1000, 2)
            time.sleep(0.1)
    finally:
        slow_release.set()
        del_rule(slow['request_id'], 'completeTask')

    total_batch_ms = round((time.perf_counter() - t_start) * 1000, 2)
    assert len(done_times) == 20, f'Only {len(done_times)}/20 finished'
    for it in items:
        assert evidence(it['app_id']) == (3, 'c', 0, 3, 2, 3, 2, 0, 0), (it['app_id'], evidence(it['app_id']))

    normal_waits = [done_times[it['request_id']] for it in normals]
    normal_p50 = round(statistics.median(normal_waits), 2)
    normal_p95 = percentile(normal_waits, 0.95)
    normal_max = round(max(normal_waits), 2)

    if baseline:
        assert completed_before_slow_release == 0, completed_before_slow_release
    else:
        assert completed_before_slow_release >= 15, (
            f'Expected >=15/19 normal tasks done before slow release, got {completed_before_slow_release}'
        )

    summary = {
        'mode': 'baseline_serial' if baseline else 'b2_bounded_pool',
        'slow_seconds': slow_seconds,
        'app_ids': [it['app_id'] for it in items],
        'slow_app_id': slow['app_id'],
        'slow_released_at_ms': slow_released_at,
        'completed_before_slow_release': completed_before_slow_release,
        'normal_total': len(normals),
        'normal_wait_p50_ms': normal_p50,
        'normal_wait_p95_ms': normal_p95,
        'normal_wait_max_ms': normal_max,
        'slow_done_ms': done_times[slow['request_id']],
        'total_batch_ms': total_batch_ms,
    }
    print(
        f"PASS B2-1 ({summary['mode']}): normal_done_before_slow_release={completed_before_slow_release}/19, "
        f"normal_p50={normal_p50}ms, normal_p95={normal_p95}ms, total_batch={total_batch_ms}ms",
        flush=True,
    )
    return summary


def run_b2_2_phase1(state_file):
    """B2-2 Phase 1: 100 due items exceeding 4+16 capacity; verify bounds & untouched retries, then pause for restart."""
    items = prepare_retry_batch(100)
    keys = [it['request_id'] for it in items]
    key_list = ",".join(f"'{k}'" for k in keys)

    # Confirm all 100 start cleanly at RETRY, attempts=1, retries=1.
    init_check = db(
        f"SELECT COUNT(*) FROM bdap_recovery WHERE request_id IN ({key_list}) "
        f"AND state='RETRY' AND attempts=1 AND retries=1"
    )
    assert init_check == '100', init_check

    # Apply 500ms delay on completeTask so 4 threads + 16 queue slots genuinely saturate over multiple 1s scan ticks!
    with LOCK:
        GLOBAL_DELAY['completeTask'] = 0.50

    db(f"UPDATE bdap_recovery SET due_at=timestampadd(microsecond,-50000,now(3)) WHERE request_id IN ({key_list})")

    metric_samples = []
    max_active = 0
    max_queue = 0
    max_in_flight = 0
    saw_saturation = False
    untouched_check_passed = False

    deadline = time.perf_counter() + 25.0
    while time.perf_counter() < deadline:
        m = request('admin', APP + 'recovery/metrics')['data']
        metric_samples.append({
            'ts_ms': round(time.time() * 1000, 2),
            'activeThreads': m['activeThreads'],
            'queueDepth': m['queueDepth'],
            'inFlight': m['inFlight'],
            'oldestDueWaitMs': m['oldestDueWaitMs'],
            'acquireSuccess': m['acquireSuccess'],
            'rejected': m['rejected'],
        })
        assert m['activeThreads'] <= m['maxThreads'], m
        assert m['queueDepth'] <= m['queueCapacity'], m
        assert m['inFlight'] <= m['maxThreads'] + m['queueCapacity'], m
        max_active = max(max_active, m['activeThreads'])
        max_queue = max(max_queue, m['queueDepth'])
        max_in_flight = max(max_in_flight, m['inFlight'])
        if m['inFlight'] >= 16:
            saw_saturation = True

        done_cnt = int(db(f"SELECT COUNT(*) FROM bdap_recovery WHERE request_id IN ({key_list}) AND state='DONE'"))
        retry_unburned = int(db(
            f"SELECT COUNT(*) FROM bdap_recovery WHERE request_id IN ({key_list}) "
            f"AND state='RETRY' AND attempts=1 AND retries=1"
        ))
        if retry_unburned > 0 and done_cnt > 0:
            untouched_check_passed = True
        # Stop partway through draining (~25+ completed) to simulate a real mid-drain restart!
        if done_cnt >= 25:
            break
        time.sleep(0.1)

    with LOCK:
        GLOBAL_DELAY['completeTask'] = 0.0

    # Snapshot mid-drain DB state right before the test harness stops & restarts the server.
    mid_states = db(
        f"SELECT state, COUNT(*) FROM bdap_recovery WHERE request_id IN ({key_list}) GROUP BY state"
    )
    # Check NO unstarted RETRY item burned extra attempts/retries while waiting for capacity!
    burned_retry = int(db(
        f"SELECT COUNT(*) FROM bdap_recovery WHERE request_id IN ({key_list}) "
        f"AND state='RETRY' AND (attempts > 1 OR retries > 1)"
    ))
    assert burned_retry == 0, f'Unstarted RETRY items burned attempts/retries: {burned_retry}'
    assert saw_saturation and untouched_check_passed, (saw_saturation, untouched_check_passed, metric_samples[:5])

    payload = {
        'items': items,
        'app_ids': [it['app_id'] for it in items],
        'max_active': max_active,
        'max_queue': max_queue,
        'max_in_flight': max_in_flight,
        'mid_states': mid_states,
        'samples': metric_samples[:20],
    }
    Path(state_file).write_text(json.dumps(payload, ensure_ascii=False, indent=2), encoding='utf-8')
    print(
        f"PAUSE B2-2 ({items[0]['app_id']}..{items[-1]['app_id']}): "
        f"max_active={max_active}/4, max_queue={max_queue}/16, max_in_flight={max_in_flight}/20, "
        f"mid_states=[{mid_states.replace(chr(10), ', ')}], burned_retry=0",
        flush=True,
    )
    return payload


def run_b2_2_phase2(state_file):
    """B2-2 Phase 2: After real server restart, wait for all 100 operations to finish & verify zero loss/duplication."""
    payload = json.loads(Path(state_file).read_text(encoding='utf-8'))
    items = payload['items']
    keys = [it['request_id'] for it in items]
    key_list = ",".join(f"'{k}'" for k in keys)

    # Check if any rows were interrupted mid-RUNNING at shutdown; expire their lease naturally or wait.
    post_restart_states = db(
        f"SELECT state, COUNT(*) FROM bdap_recovery WHERE request_id IN ({key_list}) GROUP BY state"
    )
    # If any item was killed mid-RUNNING, advance ONLY its expired lease window to avoid waiting 75s
    # (without altering attempts, receipts, or completion state).
    running_at_restart = int(db(
        f"SELECT COUNT(*) FROM bdap_recovery WHERE request_id IN ({key_list}) AND state='RUNNING'"
    ))
    if running_at_restart > 0:
        db(f"UPDATE bdap_recovery SET due_at=now(3) WHERE request_id IN ({key_list}) AND state='RUNNING'")

    deadline = time.perf_counter() + 60.0
    while time.perf_counter() < deadline:
        done_cnt = int(db(f"SELECT COUNT(*) FROM bdap_recovery WHERE request_id IN ({key_list}) AND state='DONE'"))
        if done_cnt == 100:
            break
        time.sleep(0.25)

    final_done = int(db(f"SELECT COUNT(*) FROM bdap_recovery WHERE request_id IN ({key_list}) AND state='DONE'"))
    final_running = int(db(f"SELECT COUNT(*) FROM bdap_recovery WHERE request_id IN ({key_list}) AND state='RUNNING'"))
    assert final_done == 100 and final_running == 0, (final_done, final_running)

    for it in items:
        assert evidence(it['app_id']) == (3, 'c', 0, 3, 2, 3, 2, 0, 0), (it['app_id'], evidence(it['app_id']))
        receipts = int(db(
            f"SELECT COUNT(*) FROM bocit_workflow.wf_operation WHERE request_id='{it['request_id']}' AND phase='COMPLETE'"
        ))
        assert receipts == 1, (it, receipts)

    metrics_after = request('admin', APP + 'recovery/metrics')['data']
    result = {
        'app_id_range': [items[0]['app_id'], items[-1]['app_id']],
        'max_active': payload['max_active'],
        'max_queue': payload['max_queue'],
        'max_in_flight': payload['max_in_flight'],
        'running_at_restart': running_at_restart,
        'post_restart_states': post_restart_states,
        'final_done': final_done,
        'final_running': final_running,
        'metrics_after': metrics_after,
    }
    print(
        f"PASS B2-2 ({items[0]['app_id']}..{items[-1]['app_id']}): 100/100 DONE after restart, "
        f"running_at_restart={running_at_restart}, 0 lost, 0 duplicates, 0 permanent RUNNING",
        flush=True,
    )
    return result


def run_b2_3_one(phase, order):
    """Run one B2-3 lease-takeover case using real HTTP thread (attempt=1) vs real RecoveryWorker (attempt=2).

    phase: 'START' (CREATE) or 'COMPLETE' (REVIEW)
    order: 'A_FIRST', 'B_FIRST', or 'SIMULTANEOUS'
    """
    from verify_workflow import form
    key = operation()
    if phase == 'START':
        app_id_pre = None
        def invoke_a():
            return call('admin', 'add', dict(bizId=1, formId=1, requestId=key), files=form())
        target_op = 'startInstanceByKey'
    else:
        app_id_pre = submit(1)
        claimed = claim(app_id_pre, 'reviewer')
        data = {**snapshot(claimed), 'requestId': key, '3': f'B2-3-{order}'}
        def invoke_a():
            return call('reviewer', f'submit-check-form/{app_id_pre}/1/2', data)
        target_op = 'completeTask'

    timeline = []
    a_entered = threading.Event()
    a_release = threading.Event()
    b_entered = threading.Event()
    b_release = threading.Event()
    sim_barrier = threading.Barrier(2) if order == 'SIMULTANEOUS' else None

    if order in ('A_FIRST', 'B_FIRST'):
        # Queue two hold rules on operationHistory: call #1 = Worker A (attempt=1), call #2 = Worker B (attempt=2).
        set_rule(key, 'operationHistory', [
            {'mode': 'hold_before_forward', 'entered': a_entered, 'release': a_release, 'timeout': 20.0},
            {'mode': 'hold_before_forward', 'entered': b_entered, 'release': b_release, 'timeout': 20.0},
        ])
    else:
        # SIMULTANEOUS: hold A at operationHistory until B acquires attempt=2, then synchronize BOTH right at target_op!
        set_rule(key, 'operationHistory', [
            {'mode': 'hold_before_forward', 'entered': a_entered, 'release': a_release, 'timeout': 20.0},
            {'mode': 'hold_before_forward', 'entered': b_entered, 'release': b_release, 'timeout': 20.0},
        ])
        set_rule(key, target_op, [
            {'mode': 'barrier_before_forward', 'barrier': sim_barrier, 'timeout': 15.0},
            {'mode': 'barrier_before_forward', 'barrier': sim_barrier, 'timeout': 15.0},
        ])

    a_holder = {}
    t_a = threading.Thread(target=lambda: a_holder.update({'resp': invoke_a()}))
    try:
        timeline.append({'step': 'start_worker_a', 'ts_ms': round(time.time() * 1000, 2)})
        t_a.start()
        assert a_entered.wait(timeout=10.0), f'Worker A did not reach operationHistory ({phase}/{order})'
        st_a = db(f"SELECT state, attempts FROM bdap_recovery WHERE request_id='{key}'").split()
        assert st_a == ['RUNNING', '1'], (phase, order, st_a)
        timeline.append({'step': 'worker_a_acquired_attempt_1', 'ts_ms': round(time.time() * 1000, 2)})

        # Expire ONLY this test row's lease so real ApprovalRecoveryWorker acquires attempt=2!
        db(f"UPDATE bdap_recovery SET due_at=timestampadd(second,-1,now(3)) "
           f"WHERE request_id='{key}' AND state='RUNNING' AND attempts=1")
        assert b_entered.wait(timeout=10.0), f'Worker B did not take over expired lease ({phase}/{order})'
        st_b = db(f"SELECT state, attempts FROM bdap_recovery WHERE request_id='{key}'").split()
        assert st_b == ['RUNNING', '2'], (phase, order, st_b)
        timeline.append({'step': 'worker_b_acquired_attempt_2', 'ts_ms': round(time.time() * 1000, 2)})

        if order == 'A_FIRST':
            timeline.append({'step': 'release_a_first', 'ts_ms': round(time.time() * 1000, 2)})
            a_release.set()
            t_a.join(timeout=15.0)
            # Worker A (attempt=1) must be fenced off in business DB even after advancing engine!
            st_mid = db(f"SELECT state, attempts FROM bdap_recovery WHERE request_id='{key}'").split()
            assert st_mid == ['RUNNING', '2'], (phase, order, st_mid)
            timeline.append({'step': 'worker_a_fenced_release_b', 'ts_ms': round(time.time() * 1000, 2)})
            b_release.set()
        elif order == 'B_FIRST':
            timeline.append({'step': 'release_b_first', 'ts_ms': round(time.time() * 1000, 2)})
            b_release.set()
            wait(key, 'DONE', 15)
            timeline.append({'step': 'worker_b_committed_done_release_a', 'ts_ms': round(time.time() * 1000, 2)})
            a_release.set()
            t_a.join(timeout=15.0)
        else:
            # Release both from operationHistory so both observe NOT_STARTED/NOT_APPLIED and collide at target_op!
            timeline.append({'step': 'release_both_simultaneously', 'ts_ms': round(time.time() * 1000, 2)})
            a_release.set()
            b_release.set()
            t_a.join(timeout=20.0)
    finally:
        a_release.set()
        b_release.set()
        if sim_barrier is not None:
            try:
                sim_barrier.abort()
            except Exception:
                pass
        del_rule(key, 'operationHistory')
        del_rule(key, target_op)
        t_a.join(timeout=15.0)

    final_row = wait(key, 'DONE', 25)
    app_id = final_row['app_id']
    exec_id = final_row['execution_id']
    ev_list = events(key)

    # Verify engine receipts, process instances, historical tasks, business comments, and notifications!
    wf_complete = int(db(
        f"SELECT COUNT(*) FROM bocit_workflow.wf_operation WHERE request_id='{key}' AND phase='COMPLETE'"
    ))
    assert wf_complete == 1, (phase, order, wf_complete)
    if phase == 'START':
        wf_start = int(db(
            f"SELECT COUNT(*) FROM bocit_workflow.wf_operation WHERE request_id='{key}' AND phase='START'"
        ))
        proc_cnt = int(db(
            f"SELECT COUNT(*) FROM bocit_workflow.ACT_HI_PROCINST WHERE PROC_INST_ID_='{exec_id}'"
        ))
        apps_with_exec = int(db(f"SELECT COUNT(*) FROM bdap_app WHERE execution_id='{exec_id}'"))
        assert wf_start == 1 and proc_cnt == 1 and apps_with_exec == 1, (wf_start, proc_cnt, apps_with_exec)
        assert evidence(app_id) == (1, 'p', 0, 1, 1, 2, 2, 1, 1), evidence(app_id)
        # Finish the created app cleanly so the whole range is terminal & auditable!
        claimed = claim(app_id, 'reviewer')
        request('reviewer', APP + f'submit-check-form/{app_id}/1/2', data={**snapshot(claimed), '3': 'B2-3完结'})
        assert evidence(app_id) == (3, 'c', 0, 3, 2, 3, 2, 0, 0)
        history(app_id, '02')
    else:
        assert app_id == app_id_pre
        assert evidence(app_id) == (3, 'c', 0, 3, 2, 3, 2, 0, 0), evidence(app_id)
        history(app_id, '02')

    # Verify completion notification exists and strictly 1 COMPLETE card.
    comp_cards = int(db(f"SELECT COUNT(*) FROM bdap_inbox WHERE app_id={app_id} AND kind='COMPLETE'"))
    assert comp_cards == 1, comp_cards

    rec = {
        'phase': phase,
        'order': order,
        'app_id': app_id,
        'request_id': key,
        'execution_id': exec_id,
        'final_attempts': final_row['attempts'],
        'resolution': final_row['resolution'],
        'events': ev_list,
        'wf_complete_receipts': wf_complete,
        'timeline': timeline,
    }
    print(
        f"PASS B2-3 {phase}/{order} #{app_id}: attempts={final_row['attempts']}, "
        f"resolution={final_row['resolution']}, events={' '.join(ev_list)}",
        flush=True,
    )
    return rec


def run_b2_3():
    results = []
    for phase in ('START', 'COMPLETE'):
        for order in ('A_FIRST', 'B_FIRST', 'SIMULTANEOUS'):
            results.append(run_b2_3_one(phase, order))
    return results


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--drain', action='store_true', help='Drain any leftover RETRY rows before running')
    parser.add_argument('--baseline-b2-1', action='store_true', help='Run B2-1 on serial baseline')
    parser.add_argument('--b2-1', action='store_true', help='Run B2-1 bounded pool isolation')
    parser.add_argument('--b2-2-pause', type=str, default=None, help='Run B2-2 phase 1 (100 due items) and save state JSON')
    parser.add_argument('--b2-2-resume', type=str, default=None, help='Run B2-2 phase 2 after restart using state JSON')
    parser.add_argument('--b2-3', action='store_true', help='Run B2-3 dual-worker lease takeover (START & COMPLETE x 3 orders)')
    parser.add_argument('--out', type=str, default=None, help='Save raw JSON report')
    args = parser.parse_args()

    assert local.listening(8082) and local.listening(18083), 'Local app (8082) and engine (18083) must be running'
    login_all()

    report = {'timestamp': time.strftime('%Y-%m-%dT%H:%M:%S')}
    with relay():
        if args.drain:
            db("UPDATE bdap_recovery SET due_at=now(3) WHERE state='RETRY'")
            for _ in range(160):
                if int(db("SELECT COUNT(*) FROM bdap_recovery WHERE state IN ('PENDING','RETRY','RUNNING')")) == 0:
                    break
                time.sleep(0.25)
        if args.baseline_b2_1:
            report['B2_1'] = run_b2_1(baseline=True, slow_seconds=5.0)
        elif args.b2_2_pause:
            report['B2_2_pause'] = run_b2_2_phase1(args.b2_2_pause)
        elif args.b2_2_resume:
            report['B2_2_resume'] = run_b2_2_phase2(args.b2_2_resume)
        elif args.b2_3:
            report['B2_3'] = run_b2_3()
        elif args.b2_1:
            report['B2_1'] = run_b2_1(baseline=False, slow_seconds=5.0)
        else:
            report['B2_1'] = run_b2_1(baseline=False, slow_seconds=5.0)
            report['B2_3'] = run_b2_3()

    if args.out:
        out_path = Path(args.out)
        out_path.parent.mkdir(parents=True, exist_ok=True)
        out_path.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding='utf-8')
        print('Saved raw B2 evidence to', out_path, flush=True)
    print('PASS verify_b2', flush=True)


if __name__ == '__main__':
    main()
