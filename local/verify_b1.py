"""Batch B1 (fast duplicate request status return & batch UI) loopback verification harness.

Runs against the isolated local demo with fictional data only.
Measures first-request latency, 4-way concurrent duplicate latency, MySQL performance_schema
bdap_recovery status SQL counts, and exact engine execution counts across 10 rounds.
"""
import argparse
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from contextlib import contextmanager
from http.client import HTTPConnection
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import math
import os
from pathlib import Path
import statistics
import subprocess as sp
import sys
import threading
import time

import run as local
from verify_approval import call, db, deny, evidence
from verify_recovery import assert_pending, check_done, events, status as recovery_status, wait
from verify_workflow import (APP, BASE, claim, current, history, operation, request,
                             rows, sessions, snapshot, submit)

LOCK = threading.Lock()
COUNTS_REQ = Counter()
COUNTS_EXEC = Counter()
RULES = {}  # (selector, op) -> rule dict


def set_rule(selector, op, rule):
    with LOCK:
        RULES[(selector, op)] = rule


def del_rule(selector, op):
    with LOCK:
        RULES.pop((selector, op), None)


def clear_rules():
    with LOCK:
        RULES.clear()


class B1RelayHandler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def do_POST(self):
        if not self.path.startswith('/boc-core/workflow/'):
            return self.send_error(404)
        body = self.rfile.read(int(self.headers['Content-Length']))
        payload = json.loads(body)
        op = self.path.rsplit('/', 1)[1]
        req_id = payload.get('requestId')
        exec_id = payload.get('executionId')

        rule = None
        with LOCK:
            if req_id:
                COUNTS_REQ[(req_id, op)] += 1
            if exec_id:
                COUNTS_EXEC[(exec_id, op)] += 1
            for sel in (req_id, exec_id):
                if sel and (sel, op) in RULES:
                    rule = RULES[(sel, op)]
                    if rule.get('once'):
                        del RULES[(sel, op)]
                    break

        if rule and rule['mode'] == '503':
            return self.send_error(503)

        if rule and rule['mode'] == 'hold_before_forward':
            rule['entered'].set()
            rule['release'].wait(timeout=rule.get('timeout', 10.0))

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

        if rule and rule['mode'] == 'timeout_after_forward' and response.status == 200:
            time.sleep(rule.get('sleep', 7.0))
            return

        self.send_response(response.status)
        self.send_header('Content-Type', 'application/json')
        self.send_header('Content-Length', str(len(result)))
        self.end_headers()
        self.wfile.write(result)


@contextmanager
def relay():
    srv = ThreadingHTTPServer(('127.0.0.1', 18085), B1RelayHandler)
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


def recovery_select_digests():
    """Read MySQL performance_schema COUNT_STAR for per-request bdap_recovery SELECTs."""
    out = local.sql(
        "SELECT DIGEST_TEXT, SUM(COUNT_STAR) "
        "FROM performance_schema.events_statements_summary_by_digest "
        "WHERE SCHEMA_NAME = 'bocit_local' "
        "  AND DIGEST_TEXT LIKE 'SELECT %`bdap_recovery` WHERE `request_id` = ?' "
        "GROUP BY DIGEST_TEXT"
    )
    counts = {}
    if not out:
        return counts
    for line in out.splitlines():
        if '\t' not in line:
            continue
        digest, cnt = line.rsplit('\t', 1)
        counts[digest.strip()] = int(cnt)
    return counts


def diff_digests(before, after):
    delta = {}
    for k, v in after.items():
        d = v - before.get(k, 0)
        if d > 0:
            delta[k] = d
    return delta


def percentile(values, p):
    s = sorted(values)
    idx = max(0, math.ceil(p * len(s)) - 1)
    return round(s[idx], 2)


def run_benchmark(rounds=10, hold_seconds=2.0, baseline=False):
    """B1 core benchmark: hold first request 2s in engine, send 4 concurrent identical duplicates x 10 rounds."""
    first_latencies = []
    dup_latencies = []
    dup_sql_per_req = []
    round_records = []
    app_ids = []

    for r in range(1, rounds + 1):
        app_id = submit(1)
        app_ids.append(app_id)
        claimed = claim(app_id, 'reviewer')
        data = {**snapshot(claimed), '3': f'B1第{r}轮同意'}
        key = data['requestId']
        path = f'submit-check-form/{app_id}/1/2'

        rule = {
            'mode': 'hold_before_forward',
            'once': True,
            'entered': threading.Event(),
            'release': threading.Event(),
            'timeout': hold_seconds + 8.0,
        }
        set_rule(key, 'completeTask', rule)
        first_holder = {}

        def fire_first():
            t0 = time.perf_counter()
            try:
                first_holder['resp'] = call('reviewer', path, data)
            except Exception as exc:
                first_holder['error'] = repr(exc)
            first_holder['ms'] = round((time.perf_counter() - t0) * 1000, 2)

        first_thread = threading.Thread(target=fire_first)
        dup_results = []
        dup_digest_delta = {}

        try:
            first_thread.start()
            assert rule['entered'].wait(timeout=8.0), f'First request did not reach engine completeTask for #{app_id}'
            hold_start = time.perf_counter()

            # Confirm persisted RUNNING row with attempts=1 before firing duplicates.
            rec_state = db(f"SELECT state, attempts FROM bdap_recovery WHERE request_id='{key}'").split()
            assert rec_state == ['RUNNING', '1'], rec_state
            digests_before = recovery_select_digests()

            gate = threading.Barrier(4)

            def fire_dup(idx):
                gate.wait(timeout=8.0)
                t0 = time.perf_counter()
                resp = call('reviewer', path, data)
                ms = round((time.perf_counter() - t0) * 1000, 2)
                return {'idx': idx, 'ms': ms, 'resp': resp}

            with ThreadPoolExecutor(4) as pool:
                futures = [pool.submit(fire_dup, idx) for idx in range(4)]
                if baseline:
                    # On baseline, duplicates block until first request releases & commits.
                    remaining = hold_seconds - (time.perf_counter() - hold_start)
                    if remaining > 0:
                        time.sleep(remaining)
                    rule['release'].set()
                    dup_results = [f.result(timeout=20.0) for f in futures]
                    first_thread.join(timeout=20.0)
                    digests_after = recovery_select_digests()
                    dup_digest_delta = diff_digests(digests_before, digests_after)
                else:
                    # On B1, all 4 duplicates MUST finish quickly BEFORE the 2s hold ends!
                    dup_results = [f.result(timeout=10.0) for f in futures]
                    digests_after = recovery_select_digests()
                    dup_digest_delta = diff_digests(digests_before, digests_after)
                    # Confirm first request is still held in engine and engine call count is strictly 1.
                    assert not first_thread.is_alive() is False, 'First request finished before release'
                    assert COUNTS_REQ[(key, 'completeTask')] == 1, COUNTS_REQ[(key, 'completeTask')]
                    remaining = hold_seconds - (time.perf_counter() - hold_start)
                    if remaining > 0:
                        time.sleep(remaining)
                    rule['release'].set()
                    first_thread.join(timeout=20.0)
        finally:
            rule['release'].set()
            del_rule(key, 'completeTask')
            first_thread.join(timeout=15.0)

        assert 'error' not in first_holder, first_holder
        assert first_holder['resp']['code'] == 0 and first_holder['resp']['data'] == app_id, first_holder
        assert COUNTS_REQ[(key, 'completeTask')] == 1, COUNTS_REQ[(key, 'completeTask')]

        # Verify every duplicate reply and resolve PENDING via /recovery/{key}.
        dup_states = Counter()
        for item in dup_results:
            resp = item['resp']
            dup_latencies.append(item['ms'])
            if resp['code'] == 0:
                assert resp['data'] == app_id, resp
                dup_states['DONE'] += 1
            else:
                assert_pending(resp, key)
                dup_states['PENDING'] += 1
                final_row = recovery_status(key)
                assert final_row['state'] == 'DONE' and final_row['app_id'] == app_id, final_row

        if not baseline:
            assert dup_states['PENDING'] == 4, dup_states

        # Verify single business effect, single comment, single COMPLETE receipt.
        assert evidence(app_id) == (3, 'c', 0, 3, 2, 3, 2, 0, 0), evidence(app_id)
        receipts = int(db(
            f"SELECT COUNT(*) FROM bocit_workflow.wf_operation "
            f"WHERE request_id='{key}' AND phase='COMPLETE'"
        ))
        assert receipts == 1, receipts
        history(app_id, '02')

        # Compute recovery status SQL counts attributable to the 4 duplicates.
        total_rec_sql = sum(dup_digest_delta.values())
        if baseline:
            # Subtract the 1 trailing status() call executed by Thread 0 after attempt() returns.
            dup_total_sql = max(0, total_rec_sql - 1)
        else:
            dup_total_sql = total_rec_sql
        avg_sql_per_dup = round(dup_total_sql / 4.0, 2)
        if not baseline:
            assert avg_sql_per_dup <= 2.0, (app_id, avg_sql_per_dup, dup_digest_delta)

        first_latencies.append(first_holder['ms'])
        dup_sql_per_req.append(avg_sql_per_dup)

        rec = {
            'round': r,
            'app_id': app_id,
            'request_id': key,
            'first_ms': first_holder['ms'],
            'dup_ms': [d['ms'] for d in dup_results],
            'dup_states': dict(dup_states),
            'engine_complete_calls': COUNTS_REQ[(key, 'completeTask')],
            'recovery_select_sql_total': dup_total_sql,
            'recovery_select_sql_per_dup': avg_sql_per_dup,
            'digest_delta': dup_digest_delta,
        }
        round_records.append(rec)
        print(
            f"B1 round {r}/{rounds} #{app_id}: first={rec['first_ms']}ms, "
            f"dups={[round(x, 1) for x in rec['dup_ms']]}ms, "
            f"states={rec['dup_states']}, sql/dup={avg_sql_per_dup}, engine_calls={rec['engine_complete_calls']}",
            flush=True,
        )

    dup_p50 = round(statistics.median(dup_latencies), 2)
    dup_p95 = percentile(dup_latencies, 0.95)
    dup_max = round(max(dup_latencies), 2)
    first_p50 = round(statistics.median(first_latencies), 2)
    first_p95 = percentile(first_latencies, 0.95)
    max_sql_per_dup = max(dup_sql_per_req)
    mean_sql_per_dup = round(statistics.mean(dup_sql_per_req), 2)

    if not baseline:
        assert dup_p95 <= 500.0, f'Duplicate P95 exceeded 500ms: {dup_p95}ms'
        assert max_sql_per_dup <= 2.0, f'SQL per duplicate exceeded 2: {max_sql_per_dup}'

    summary = {
        'mode': 'baseline' if baseline else 'b1_fast_duplicate',
        'rounds': rounds,
        'hold_seconds': hold_seconds,
        'app_ids': app_ids,
        'first_requests': len(first_latencies),
        'first_p50_ms': first_p50,
        'first_p95_ms': first_p95,
        'duplicate_requests': len(dup_latencies),
        'dup_p50_ms': dup_p50,
        'dup_p95_ms': dup_p95,
        'dup_max_ms': dup_max,
        'mean_status_sql_per_dup': mean_sql_per_dup,
        'max_status_sql_per_dup': max_sql_per_dup,
        'all_engine_calls_eq_1': all(r['engine_complete_calls'] == 1 for r in round_records),
        'rounds_detail': round_records,
    }
    print(
        f"PASS B1 benchmark ({summary['mode']}): first_p50={first_p50}ms, "
        f"dup_p50={dup_p50}ms, dup_p95={dup_p95}ms, dup_max={dup_max}ms, "
        f"mean_sql/dup={mean_sql_per_dup}, max_sql/dup={max_sql_per_dup}",
        flush=True,
    )
    return summary


def run_b1_extra_cases():
    """Verify RETRY non-burn, MANUAL fast return, DONE replay, unauthorized/tamper rejection, and mixed batch."""
    out = {}

    # B1-2: Duplicate while in RETRY backoff must NOT burn retry quota or call engine.
    i_retry = submit(1)
    claimed = claim(i_retry, 'reviewer')
    data = {**snapshot(claimed), '3': 'B1-RETRY'}
    key = data['requestId']
    path = f'submit-check-form/{i_retry}/1/2'
    set_rule(key, 'completeTask', {'mode': '503', 'once': True})
    first_reply = call('reviewer', path, data)
    assert_pending(first_reply, key)
    # Pause retry timer briefly so we deterministically inspect RETRY state under 4 concurrent duplicates.
    db(f"UPDATE bdap_recovery SET due_at=timestampadd(second,15,now(3)) WHERE request_id='{key}' AND state='RETRY'")
    try:
        st_before = db(f"SELECT state, attempts, retries FROM bdap_recovery WHERE request_id='{key}'").split()
        assert st_before == ['RETRY', '1', '1'], st_before
        dig_before = recovery_select_digests()
        gate = threading.Barrier(4)
        with ThreadPoolExecutor(4) as pool:
            futs = [pool.submit(lambda: (gate.wait(8), call('reviewer', path, data))[1]) for _ in range(4)]
            replies = [f.result(timeout=10) for f in futs]
        dig_after = recovery_select_digests()
        for rep in replies:
            assert_pending(rep, key)
        st_after = db(f"SELECT state, attempts, retries FROM bdap_recovery WHERE request_id='{key}'").split()
        assert st_after == ['RETRY', '1', '1'], st_after
        assert COUNTS_REQ[(key, 'completeTask')] == 1
        sql_delta = sum(diff_digests(dig_before, dig_after).values())
        assert sql_delta / 4.0 <= 2.0, sql_delta
    finally:
        db(f"UPDATE bdap_recovery SET due_at=now(3) WHERE request_id='{key}' AND state='RETRY'")
    check_done(i_retry, key, 'DELIVERED', 2)
    assert evidence(i_retry) == (3, 'c', 0, 3, 2, 3, 2, 0, 0)
    # B1-4: Replay after DONE returns immediate code=0 with 0 recovery queries and 0 extra engine calls.
    dig_done_before = recovery_select_digests()
    calls_before = COUNTS_REQ[(key, 'completeTask')]
    done_replay = call('reviewer', path, data)
    dig_done_after = recovery_select_digests()
    assert done_replay['code'] == 0 and done_replay['data'] == i_retry, done_replay
    assert COUNTS_REQ[(key, 'completeTask')] == calls_before
    assert sum(diff_digests(dig_done_before, dig_done_after).values()) == 0
    out['b1_2_retry_and_done_replay'] = {
        'app_id': i_retry,
        'retry_dup_sql_per_req': round(sql_delta / 4.0, 2),
        'done_replay_sql': 0,
        'engine_calls_total': COUNTS_REQ[(key, 'completeTask')],
    }
    print(f"PASS B1-2/4 #{i_retry}: RETRY duplicates preserved quota (attempts=1,retries=1), DONE replay 0 SQL", flush=True)

    # B1-3: Duplicate while MANUAL returns MANUAL immediately without extra attempts.
    i_man = submit(1)
    claimed_m = claim(i_man, 'reviewer')
    data_m = {**snapshot(claimed_m), '3': 'B1-MANUAL'}
    key_m = data_m['requestId']
    path_m = f'submit-check-form/{i_man}/1/2'
    set_rule(key_m, 'completeTask', {'mode': '503', 'once': False})
    try:
        assert_pending(call('reviewer', path_m, data_m), key_m)
        st_man = wait(key_m, 'MANUAL', 40)
        assert st_man['attempts'] == 4 and COUNTS_REQ[(key_m, 'completeTask')] == 4
        t0 = time.perf_counter()
        man_dup = call('reviewer', path_m, data_m)
        man_ms = round((time.perf_counter() - t0) * 1000, 2)
        assert man_dup['code'] != 0 and man_dup.get('state') == 'MANUAL' and man_dup.get('requestId') == key_m, man_dup
        assert COUNTS_REQ[(key_m, 'completeTask')] == 4
        # Other user cannot read recovery status
        assert sessions['reviewer2'].get(BASE + APP + 'recovery/' + key_m, timeout=10).json()['code'] != 0
    finally:
        del_rule(key_m, 'completeTask')
    request('admin', APP + f'recovery/{key_m}/retry', data={})
    check_done(i_man, key_m, 'DELIVERED', 5)
    assert evidence(i_man) == (3, 'c', 0, 3, 2, 3, 2, 0, 0)
    out['b1_3_manual_fast_return'] = {'app_id': i_man, 'manual_dup_ms': man_ms, 'state': man_dup['state']}
    print(f"PASS B1-3 #{i_man}: MANUAL duplicate returned immediately ({man_ms}ms), visibility enforced", flush=True)

    # B1-5: Unauthorized user / tampered opinion rejected immediately while first request is RUNNING.
    i_sec = submit(1)
    claimed_s = claim(i_sec, 'reviewer')
    data_s = {**snapshot(claimed_s), '3': '原意见'}
    key_s = data_s['requestId']
    path_s = f'submit-check-form/{i_sec}/1/2'
    rule_s = {
        'mode': 'hold_before_forward',
        'once': True,
        'entered': threading.Event(),
        'release': threading.Event(),
        'timeout': 10.0,
    }
    set_rule(key_s, 'completeTask', rule_s)
    holder_s = {}
    t_s = threading.Thread(target=lambda: holder_s.update({'resp': call('reviewer', path_s, data_s)}))
    try:
        t_s.start()
        assert rule_s['entered'].wait(timeout=8.0)
        # Different user reusing requestId -> rejected, no state/requestId leak
        bad_user = call('reviewer2', path_s, data_s)
        assert bad_user['code'] != 0 and '操作号' in bad_user['msg'] and bad_user.get('state') is None, bad_user
        # Same user tampering comment -> rejected, no state/requestId leak
        bad_body = call('reviewer', path_s, {**data_s, '3': '被篡改的意见'})
        assert bad_body['code'] != 0 and '操作号' in bad_body['msg'] and bad_body.get('state') is None, bad_body
        assert COUNTS_REQ[(key_s, 'completeTask')] == 1
    finally:
        rule_s['release'].set()
        del_rule(key_s, 'completeTask')
        t_s.join(timeout=15.0)
    assert holder_s['resp']['code'] == 0 and holder_s['resp']['data'] == i_sec
    assert evidence(i_sec) == (3, 'c', 0, 3, 2, 3, 2, 0, 0)
    out['b1_5_tamper_while_running'] = {
        'app_id': i_sec,
        'other_user_msg': bad_user['msg'],
        'tampered_body_msg': bad_body['msg'],
    }
    print(f"PASS B1-5 #{i_sec}: impersonation & tampered opinion rejected immediately during RUNNING", flush=True)

    # B1-7: Mixed batch processAll while one item is RUNNING, one is DONE, one is REJECTED.
    a_run, b_done, c_rej = submit(1), submit(1), submit(1)
    row_a = claim(a_run, 'reviewer')
    row_b = claim(b_done, 'reviewer')
    row_c = claim(c_rej, 'reviewer2')  # owned by reviewer2 => reviewer rejected!
    snap_a, snap_b, snap_c = snapshot(row_a), snapshot(row_b), snapshot(row_c)
    key_a = snap_a['requestId']
    rule_a = {
        'mode': 'hold_before_forward',
        'once': True,
        'entered': threading.Event(),
        'release': threading.Event(),
        'timeout': 10.0,
    }
    set_rule(key_a, 'completeTask', rule_a)
    first_batch_holder = {}
    t_a = threading.Thread(target=lambda: first_batch_holder.update({
        'resp': call('reviewer', 'processAll', json=[snap_a])
    }))
    try:
        t_a.start()
        assert rule_a['entered'].wait(timeout=8.0)
        t0 = time.perf_counter()
        mixed = call('reviewer', 'processAll', json=[snap_a, snap_b, snap_c])
        mixed_ms = round((time.perf_counter() - t0) * 1000, 2)
        assert mixed['code'] != 0 and mixed_ms <= 1000.0, (mixed_ms, mixed)
        states = {it['appId']: it['state'] for it in mixed['items']}
        assert states == {a_run: 'PENDING', b_done: 'DONE', c_rej: 'REJECTED'}, mixed
        assert str(a_run) in mixed['data'] and str(c_rej) in mixed['data'] and str(b_done) not in mixed['data']
    finally:
        rule_a['release'].set()
        del_rule(key_a, 'completeTask')
        t_a.join(timeout=15.0)
    assert first_batch_holder['resp']['code'] == 0
    assert recovery_status(key_a)['state'] == 'DONE'
    assert evidence(a_run) == (3, 'c', 0, 3, 2, 2, 2, 0, 0)
    assert evidence(b_done) == (3, 'c', 0, 3, 2, 2, 2, 0, 0)
    # Finish c_rej cleanly by its owner reviewer2
    request('reviewer2', APP + f'submit-check-form/{c_rej}/1/2', data=snapshot(row_c))
    assert evidence(c_rej) == (3, 'c', 0, 3, 2, 2, 2, 0, 0)
    out['b1_7_mixed_batch'] = {
        'app_ids': [a_run, b_done, c_rej],
        'mixed_ms': mixed_ms,
        'items': mixed['items'],
    }
    print(f"PASS B1-7 #{a_run},#{b_done},#{c_rej}: mixed batch returned PENDING/DONE/REJECTED fast ({mixed_ms}ms)", flush=True)
    return out


def run_batch_ui():
    """Run Playwright Chrome verification for mixed batch UI (DONE/PENDING/REJECTED + per-item query + no auto-resubmit)."""
    a_pend, b_ok, c_rej = submit(1), submit(1), submit(1)
    row_a = claim(a_pend, 'reviewer')
    row_b = claim(b_ok, 'reviewer')
    row_c = claim(c_rej, 'reviewer2')  # reviewer does not own c_rej -> REJECTED!
    # Also prepare one MANUAL item so all 4 batch states (DONE, PENDING, MANUAL, REJECTED) are tested in browser!
    d_man = submit(1)
    row_d = claim(d_man, 'reviewer')
    man_key = operation()
    set_rule(man_key, 'completeTask', {'mode': '503', 'once': False})
    try:
        r_man = call('reviewer', 'processAll', json=[dict(snapshot(row_d), requestId=man_key)])
        assert r_man['items'][0]['state'] == 'PENDING', r_man
        wait(man_key, 'MANUAL', 40)
    finally:
        del_rule(man_key, 'completeTask')

    # Inject a single 503 on a_pend's batch requestId so processAll returns PENDING immediately and recovers in ~2s.
    pend_key = operation()
    ok_key = operation()
    rej_key = operation()
    set_rule(pend_key, 'completeTask', {'mode': '503', 'once': True})

    items_payload = [
        {'appId': b_ok, 'taskId': row_b['taskId'], 'version': row_b['version'], 'requestId': ok_key},
        {'appId': a_pend, 'taskId': row_a['taskId'], 'version': row_a['version'], 'requestId': pend_key},
        {'appId': d_man, 'taskId': row_d['taskId'], 'version': row_d['version'], 'requestId': man_key},
        {'appId': c_rej, 'taskId': row_c['taskId'], 'version': row_c['version'], 'requestId': rej_key},
    ]

    env = dict(os.environ)
    local_nm = str((local.DATA / 'node_modules').resolve())
    env['NODE_PATH'] = local_nm + (os.pathsep + env['NODE_PATH'] if env.get('NODE_PATH') else '')
    proc = sp.run(
        ['node', 'local/verify_b1_batch_ui.js', json.dumps(items_payload)],
        env=env,
        capture_output=True,
        text=True,
        encoding='utf-8',
        errors='replace',
        timeout=90,
    )
    print(proc.stdout, end='', flush=True)
    if proc.stderr:
        print(proc.stderr, end='', file=sys.stderr, flush=True)
    assert proc.returncode == 0, f'verify_b1_batch_ui.js failed (exit {proc.returncode})'

    # Requeue MANUAL item and finish REJECTED item so all 4 apps end cleanly!
    request('admin', APP + f'recovery/{man_key}/retry', data={})
    check_done(d_man, man_key, 'DELIVERED', 5)
    request('reviewer2', APP + f'submit-check-form/{c_rej}/1/2', data=snapshot(row_c))
    for i in (a_pend, b_ok, c_rej, d_man):
        assert evidence(i) == (3, 'c', 0, 3, 2, 2, 2, 0, 0), (i, evidence(i))
    print(f"PASS B1 batch UI #{a_pend},#{b_ok},#{c_rej},#{d_man}: all 4 states verified in Chrome & finalized", flush=True)
    return {'app_ids': [a_pend, b_ok, c_rej, d_man], 'stdout': proc.stdout.strip()}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--baseline', action='store_true', help='Run B1 10-round benchmark on baseline 9a0a527')
    parser.add_argument('--ui', action='store_true', help='Run Playwright batch UI verification')
    parser.add_argument('--rounds', type=int, default=10, help='Benchmark rounds (default 10)')
    parser.add_argument('--hold', type=float, default=2.0, help='Engine hold duration in seconds (default 2.0)')
    parser.add_argument('--out', type=str, default=None, help='Path to save raw JSON report')
    args = parser.parse_args()

    assert local.listening(8082) and local.listening(18083), 'Local app (8082) and workflow engine (18083) must be running'
    login_all()

    report = {'timestamp': time.strftime('%Y-%m-%dT%H:%M:%S'), 'baseline': args.baseline}
    with relay():
        if args.ui:
            report['batch_ui'] = run_batch_ui()
        elif args.baseline:
            report['benchmark'] = run_benchmark(rounds=args.rounds, hold_seconds=args.hold, baseline=True)
        else:
            report['benchmark'] = run_benchmark(rounds=args.rounds, hold_seconds=args.hold, baseline=False)
            report['extra_cases'] = run_b1_extra_cases()

    if args.out:
        out_path = Path(args.out)
        out_path.parent.mkdir(parents=True, exist_ok=True)
        out_path.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding='utf-8')
        print('Saved raw B1 evidence to', out_path, flush=True)
    print('PASS verify_b1', flush=True)


if __name__ == '__main__':
    main()
