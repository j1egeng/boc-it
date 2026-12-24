"""Batch A (short transactions for CLAIM/RELEASE/REASSIGN) loopback verification harness.

Runs against the isolated local demo with fictional data only.
Never logs workflow tokens, passwords, sessions, or full request payloads.
"""
import argparse
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from contextlib import contextmanager
from http.client import HTTPConnection
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
from pathlib import Path
import re
import subprocess as sp
import sys
import threading
import time

import run as local
from verify_approval import call, db, deny, evidence, race
from verify_notifications import card
from verify_recovery import assert_pending, check_done, events, wait
from verify_workflow import (APP, BASE, claim, current, history, operation, request,
                             review, rows, sessions, snapshot, submit)

LOCK = threading.Lock()
COUNTS_EXEC = Counter()
COUNTS_REQ = Counter()
ENGINE_RULES = {}   # key: (selector, op) -> rule dict; selector is executionId or requestId
BARRIERS = {}       # key: requestId -> barrier dict
TIMELINES = []


def now_ms():
    return round(time.time() * 1000, 2)


def clear_hooks():
    with LOCK:
        ENGINE_RULES.clear()
        BARRIERS.clear()


def set_rule(selector, op, rule):
    with LOCK:
        ENGINE_RULES[(selector, op)] = rule


def del_rule(selector, op):
    with LOCK:
        ENGINE_RULES.pop((selector, op), None)


def set_barrier(req_id, timeout=15.0):
    b = {
        'entered': threading.Event(),
        'release': threading.Event(),
        'timeout': timeout,
        'entered_at_ms': None,
        'released_at_ms': None,
        'meta': None,
    }
    with LOCK:
        BARRIERS[req_id] = b
    return b


def del_barrier(req_id):
    with LOCK:
        BARRIERS.pop(req_id, None)


class WorkflowRelayHandler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def do_POST(self):
        if not self.path.startswith('/boc-core/workflow/'):
            return self.send_error(404)
        body = self.rfile.read(int(self.headers['Content-Length']))
        payload = json.loads(body)
        op = self.path.rsplit('/', 1)[1]
        exec_id = payload.get('executionId')
        req_id = payload.get('requestId')

        rule = None
        with LOCK:
            if exec_id:
                COUNTS_EXEC[(exec_id, op)] += 1
            if req_id:
                COUNTS_REQ[(req_id, op)] += 1
            for sel in (req_id, exec_id):
                if sel and (sel, op) in ENGINE_RULES:
                    rule = ENGINE_RULES[(sel, op)]
                    if rule.get('once'):
                        del ENGINE_RULES[(sel, op)]
                    break

        if rule and rule['mode'] == '503':
            return self.send_error(503)

        if rule and rule['mode'] == 'hold_before_forward':
            rule['entered_at_ms'] = now_ms()
            rule['entered'].set()
            rule['release'].wait(timeout=rule.get('timeout', 10.0))
            rule['released_at_ms'] = now_ms()

        if rule and rule['mode'] == 'timeout_before_forward':
            rule['entered_at_ms'] = now_ms()
            if 'entered' in rule:
                rule['entered'].set()
            time.sleep(rule.get('sleep', 4.0))
            return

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
            time.sleep(rule.get('sleep', 4.0))
            return

        if rule and rule['mode'] == 'mutate_data' and response.status == 200:
            parsed = json.loads(result.decode('utf-8'))
            if isinstance(parsed.get('data'), dict):
                rule['mutator'](parsed['data'])
            result = json.dumps(parsed).encode('utf-8')

        self.send_response(response.status)
        self.send_header('Content-Type', 'application/json')
        self.send_header('Content-Length', str(len(result)))
        self.end_headers()
        self.wfile.write(result)


class BarrierHandler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def do_POST(self):
        if self.path != '/barrier/after-verify':
            return self.send_error(404)
        body = self.rfile.read(int(self.headers['Content-Length']))
        payload = json.loads(body)
        req_id = payload.get('requestId')
        with LOCK:
            b = BARRIERS.get(req_id)
        if b is not None:
            b['meta'] = {k: payload.get(k) for k in ('appId', 'action', 'executionId', 'taskId', 'version')}
            b['entered_at_ms'] = now_ms()
            b['entered'].set()
            b['release'].wait(timeout=b.get('timeout', 15.0))
            b['released_at_ms'] = now_ms()
        out = b'{"ok":true}'
        self.send_response(200)
        self.send_header('Content-Type', 'application/json')
        self.send_header('Content-Length', str(len(out)))
        self.end_headers()
        self.wfile.write(out)


@contextmanager
def servers(enable_barrier=True):
    relay_srv = ThreadingHTTPServer(('127.0.0.1', 18085), WorkflowRelayHandler)
    relay_thread = threading.Thread(target=relay_srv.serve_forever, daemon=True)
    relay_thread.start()
    barrier_srv = None
    barrier_thread = None
    if enable_barrier:
        barrier_srv = ThreadingHTTPServer(('127.0.0.1', 18086), BarrierHandler)
        barrier_thread = threading.Thread(target=barrier_srv.serve_forever, daemon=True)
        barrier_thread.start()
    try:
        yield
    finally:
        clear_hooks()
        relay_srv.shutdown()
        relay_srv.server_close()
        relay_thread.join(timeout=5)
        if barrier_srv is not None:
            barrier_srv.shutdown()
            barrier_srv.server_close()
            barrier_thread.join(timeout=5)


def probe_row_lock(app_id):
    """Run the exact specification lock probe on an independent MySQL connection."""
    query = (
        "START TRANSACTION;\n"
        f"SELECT id FROM bdap_app WHERE id = {int(app_id)} FOR UPDATE NOWAIT;\n"
        "ROLLBACK;\n"
    )
    cmd = [
        'mysql', '--no-defaults', '--force', '-h127.0.0.1', f'-P{local.DBPORT}',
        '-uroot', '--default-character-set=utf8mb4', '-BN', 'bocit_local',
    ]
    t0 = time.perf_counter()
    res = sp.run(
        cmd,
        input=query.encode('utf-8'),
        capture_output=True,
        timeout=8,
        env=dict(os.environ, MYSQL_PWD=(local.DATA / 'root.key').read_text().strip()),
    )
    elapsed_ms = round((time.perf_counter() - t0) * 1000, 2)
    stdout = res.stdout.decode('utf-8', 'replace').strip()
    stderr = res.stderr.decode('utf-8', 'replace').strip()
    lines = [ln.strip() for ln in stdout.splitlines() if ln.strip()]
    acquired = (res.returncode == 0 and stderr == '' and lines == [str(int(app_id))])
    lock_conflict = ('3572' in stderr or 'NOWAIT' in stderr)
    active_locking_trx = int(db(
        "SELECT COUNT(*) FROM information_schema.innodb_trx "
        "WHERE trx_state IN ('RUNNING','LOCK WAIT') AND trx_rows_locked > 0"
    ))
    return {
        'app_id': int(app_id),
        'returncode': res.returncode,
        'stdout': stdout,
        'stderr': stderr,
        'acquired': acquired,
        'lock_conflict': lock_conflict,
        'probe_ms': elapsed_ms,
        'active_locking_trx': active_locking_trx,
    }


def app_snapshot(app_id):
    row = db(
        f"SELECT id, version, status, IFNULL(owner_id,0), IFNULL(owner,'<NONE>'), "
        f"IFNULL(task_id,'<NONE>'), IFNULL(task,'<NONE>'), IFNULL(contacted_with,'<NONE>') "
        f"FROM bdap_app WHERE id={int(app_id)}"
    )
    ops = int(db(f"SELECT COUNT(*) FROM bdap_operation WHERE app_id={int(app_id)}"))
    comments = int(db(f"SELECT COUNT(*) FROM bdap_comment WHERE app_id={int(app_id)}"))
    inbox_live = int(db(f"SELECT COUNT(*) FROM bdap_inbox WHERE app_id={int(app_id)} AND retired_at IS NULL"))
    inbox_total = int(db(f"SELECT COUNT(*) FROM bdap_inbox WHERE app_id={int(app_id)}"))
    parts = row.split('\t')
    def norm(v):
        return '' if v == '<NONE>' else v
    return {
        'app_id': int(parts[0]),
        'version': int(parts[1]),
        'status': parts[2],
        'owner_id': int(parts[3]),
        'owner': norm(parts[4]),
        'task_id': norm(parts[5]),
        'task': norm(parts[6]),
        'contacted_with': norm(parts[7]),
        'operations': ops,
        'comments': comments,
        'inbox_live': inbox_live,
        'inbox_total': inbox_total,
    }


def op_exists(req_id):
    return int(db(f"SELECT COUNT(*) FROM bdap_operation WHERE request_id='{req_id}'"))


def login_all():
    for user in ('admin', 'reviewer', 'reviewer2', 'dispatcher', 'lead', 'operator', 'outside'):
        rows(user, 'listPending')


def finish_app(app_id, user='reviewer'):
    row = current(app_id)
    if row['status'] == 'c' or row['status'] == 'x':
        return
    if row.get('ownerId') is None:
        claimed = claim(app_id, user)
    else:
        owner_id = row['ownerId']
        user = {2: 'reviewer', 43: 'reviewer2', 46: 'dispatcher', 41: 'lead', 42: 'operator'}[owner_id]
        claimed = current(app_id, user, 'listProcessing')
    data = {**snapshot(claimed), '3': '测试办结'}
    request(user, APP + f'submit-check-form/{app_id}/1/2', data=data)


def run_a1(rounds=10, expect_conflict=False):
    """A1: Hang searchInstanceStatus for CLAIM, REASSIGN, RELEASE and probe bdap_app row lock."""
    log_path = local.DATA / 'app.log'
    log_offset = log_path.stat().st_size if log_path.exists() else 0
    records = []
    app_ids = []

    for r in range(1, rounds + 1):
        app_id = submit(1)
        app_ids.append(app_id)
        app_row = current(app_id)
        exec_id = app_row['executionId']

        actions = [
            ('CLAIM', 'dispatcher', f'claim/{app_id}', lambda: snapshot(current(app_id, 'dispatcher', 'listPending'))),
            ('REASSIGN', 'dispatcher', 'reassign', lambda: dict(snapshot(current(app_id, 'dispatcher', 'listProcessing')), targetId=2)),
            ('RELEASE', 'reviewer', f'release/{app_id}', lambda: snapshot(current(app_id, 'reviewer', 'listProcessing'))),
        ]

        for action_name, user, path, data_fn in actions:
            data = data_fn()
            rule = {
                'mode': 'hold_before_forward',
                'once': True,
                'entered': threading.Event(),
                'release': threading.Event(),
                'timeout': 10.0,
            }
            set_rule(exec_id, 'searchInstanceStatus', rule)
            holder = {}

            def invoke():
                t0 = time.perf_counter()
                try:
                    holder['resp'] = call(user, path, data)
                except Exception as exc:
                    holder['error'] = repr(exc)
                holder['http_ms'] = round((time.perf_counter() - t0) * 1000, 2)

            worker = threading.Thread(target=invoke)
            try:
                worker.start()
                assert rule['entered'].wait(timeout=8.0), f'Engine searchInstanceStatus not reached for {action_name} #{app_id}'
                probe = probe_row_lock(app_id)
            finally:
                rule['release'].set()
                del_rule(exec_id, 'searchInstanceStatus')
                worker.join(timeout=15.0)

            assert 'error' not in holder, holder
            assert holder['resp']['code'] == 0 and holder['resp']['data'] == app_id, holder
            if expect_conflict:
                assert probe['lock_conflict'] and not probe['acquired'], probe
            else:
                assert probe['acquired'] and not probe['lock_conflict'], probe

            records.append({
                'round': r,
                'app_id': app_id,
                'execution_id': exec_id,
                'action': action_name,
                'request_id': data['requestId'],
                'http_ms': holder['http_ms'],
                'probe': probe,
            })

        finish_app(app_id, 'reviewer')
        print(f"A1 round {r}/{rounds} #{app_id}: " + ', '.join(
            f"{rec['action']}={'CONFLICT' if rec['probe']['lock_conflict'] else 'LOCK_OK'}({rec['probe']['probe_ms']}ms)"
            for rec in records[-3:]
        ), flush=True)

    verify_logs = []
    raw_verify_log_lines = []
    if not expect_conflict and log_path.exists():
        with log_path.open('r', encoding='utf-8', errors='replace') as fh:
            fh.seek(log_offset)
            text = fh.read()
        pattern = re.compile(
            r'Ownership verify app=(\d+) action=(\w+) executionId=(\S+) taskId=(\S+) '
            r'txActive=(true|false) boundConnections=(\d+) boundSqlSessions=(\d+)'
        )
        seen_per_app = Counter()
        for line in text.splitlines():
            m = pattern.search(line)
            if not m:
                continue
            aid = int(m.group(1))
            if aid in app_ids:
                entry = {
                    'app_id': aid,
                    'action': m.group(2),
                    'execution_id': m.group(3),
                    'task_id': m.group(4),
                    'txActive': m.group(5) == 'true',
                    'boundConnections': int(m.group(6)),
                    'boundSqlSessions': int(m.group(7)),
                }
                assert entry['txActive'] is False, entry
                assert entry['boundConnections'] == 0, entry
                assert entry['boundSqlSessions'] == 0, entry
                # First 3 ownership verifies per app are the probed CLAIM, REASSIGN, RELEASE.
                seen_per_app[aid] += 1
                if seen_per_app[aid] <= 3:
                    verify_logs.append(entry)
                    raw_verify_log_lines.append(line.strip())
        assert len(verify_logs) == len(records), (len(verify_logs), len(records))

    summary = {
        'mode': 'baseline' if expect_conflict else 'short_tx',
        'rounds': rounds,
        'total_probes': len(records),
        'acquired_count': sum(1 for r in records if r['probe']['acquired']),
        'conflict_count': sum(1 for r in records if r['probe']['lock_conflict']),
        'active_locking_trx_nonzero': sum(1 for r in records if r['probe']['active_locking_trx'] > 0),
        'verify_log_count': len(verify_logs),
        'all_no_tx_no_conn': all(
            (not e['txActive'] and e['boundConnections'] == 0 and e['boundSqlSessions'] == 0)
            for e in verify_logs
        ) if not expect_conflict else None,
        'app_ids': app_ids,
        'records': records,
        'verify_logs': verify_logs,
        'raw_verify_log_lines': raw_verify_log_lines,
    }
    print(
        f"PASS A1 ({summary['mode']}): acquired={summary['acquired_count']}/{summary['total_probes']}, "
        f"conflicts={summary['conflict_count']}/{summary['total_probes']}, "
        f"verify_logs_no_tx={summary['verify_log_count']}",
        flush=True,
    )
    return summary


def run_paused_ownership(user, path, data, while_paused_fn):
    """Pause an ownership request AFTER precheck+verify, BEFORE short write commit."""
    req_id = data['requestId']
    b = set_barrier(req_id, timeout=15.0)
    holder = {}
    timeline = []

    def invoke():
        timeline.append({'event': 'request_start', 'ts_ms': now_ms()})
        try:
            holder['resp'] = call(user, path, data)
        except Exception as exc:
            holder['error'] = repr(exc)
        timeline.append({'event': 'request_end', 'ts_ms': now_ms()})

    t = threading.Thread(target=invoke)
    intervene_result = None
    try:
        t.start()
        assert b['entered'].wait(timeout=10.0), f'Barrier not reached for {req_id}'
        timeline.append({'event': 'paused_after_verify', 'ts_ms': b['entered_at_ms'], 'meta': b['meta']})
        intervene_result = while_paused_fn(timeline)
    finally:
        b['release'].set()
        del_barrier(req_id)
        t.join(timeout=15.0)
    timeline.append({'event': 'barrier_released', 'ts_ms': b['released_at_ms']})
    assert 'error' not in holder, holder
    return holder['resp'], timeline, intervene_result


def run_a2():
    """A2: State mutations after precheck+verify, before short write commit."""
    cases = {}

    # A2-1: A prechecks CLAIM, B claims first, A resumes -> A rejected, B intact.
    i1 = submit(1)
    pending1 = current(i1, 'reviewer', 'listPending')
    req_a = snapshot(pending1)

    def b_claims(tl):
        tl.append({'event': 'b_claim_start', 'ts_ms': now_ms()})
        res_b = call('reviewer2', f'claim/{i1}', snapshot(pending1))
        assert res_b['code'] == 0 and res_b['data'] == i1, res_b
        tl.append({'event': 'b_claim_done', 'ts_ms': now_ms()})
        return app_snapshot(i1)

    resp_a, tl1, snap_before_resume = run_paused_ownership('reviewer', f'claim/{i1}', req_a, b_claims)
    snap_after = app_snapshot(i1)
    assert resp_a['code'] != 0 and '任务已变更' in resp_a['msg'], resp_a
    assert snap_after == snap_before_resume, (snap_before_resume, snap_after)
    assert snap_after['owner_id'] == 43 and snap_after['version'] == 2
    assert op_exists(req_a['requestId']) == 0
    finish_app(i1, 'reviewer2')
    cases['a2_1_b_claims_first'] = {
        'app_id': i1, 'a_response': resp_a, 'before_resume': snap_before_resume,
        'after_resume': snap_after, 'timeline': tl1,
    }
    print(f"PASS A2-1 #{i1}: B claimed during A's post-verify pause; A rejected cleanly", flush=True)

    # A2-2: A prechecks REASSIGN (v2), meanwhile release (v3) + reclaim (v4), A resumes -> rejected.
    i2 = submit(1)
    claimed2 = claim(i2, 'dispatcher')
    req_a2 = dict(snapshot(claimed2), targetId=2)

    def release_reclaim(tl):
        tl.append({'event': 'release_start', 'ts_ms': now_ms()})
        request('dispatcher', APP + f'release/{i2}', data=snapshot(claimed2))
        reclaimed = claim(i2, 'dispatcher')
        assert reclaimed['taskId'] == claimed2['taskId'] and reclaimed['version'] == claimed2['version'] + 2
        tl.append({'event': 'reclaim_done', 'ts_ms': now_ms(), 'version': reclaimed['version']})
        return app_snapshot(i2)

    resp_a2, tl2, snap2_before = run_paused_ownership('dispatcher', 'reassign', req_a2, release_reclaim)
    snap2_after = app_snapshot(i2)
    assert resp_a2['code'] != 0 and '任务已变更' in resp_a2['msg'], resp_a2
    assert snap2_after == snap2_before
    assert snap2_after['version'] == 4 and snap2_after['owner_id'] == 46 and snap2_after['comments'] == 1
    assert op_exists(req_a2['requestId']) == 0
    finish_app(i2, 'dispatcher')
    cases['a2_2_release_and_reclaim'] = {
        'app_id': i2, 'a_response': resp_a2, 'before_resume': snap2_before,
        'after_resume': snap2_after, 'timeline': tl2,
    }
    print(f"PASS A2-2 #{i2}: release+reclaim bumped version 2->4; stale REASSIGN rejected", flush=True)

    # A2-3: Reassign target disabled after precheck+verify, before commit.
    i3 = submit(1)
    claimed3 = claim(i3, 'dispatcher')
    req_a3 = dict(snapshot(claimed3), targetId=43)
    snap3_initial = app_snapshot(i3)
    try:
        def disable_target(tl):
            db("UPDATE sys_user SET status='1' WHERE user_id=43")
            tl.append({'event': 'target_disabled', 'ts_ms': now_ms(), 'target_id': 43})
            return app_snapshot(i3)

        resp_a3, tl3, _ = run_paused_ownership('dispatcher', 'reassign', req_a3, disable_target)
        snap3_after = app_snapshot(i3)
        assert resp_a3['code'] != 0 and '不可用' in resp_a3['msg'], resp_a3
        assert snap3_after == snap3_initial
        assert op_exists(req_a3['requestId']) == 0
    finally:
        db("UPDATE sys_user SET status='0' WHERE user_id=43")
    finish_app(i3, 'dispatcher')
    cases['a2_3_target_disabled'] = {
        'app_id': i3, 'a_response': resp_a3, 'before': snap3_initial,
        'after': snap3_after, 'timeline': tl3,
    }
    print(f"PASS A2-3 #{i3}: disabled target rejected at short commit; zero mutations", flush=True)

    # A2-4a: Actor claim role revoked after precheck+verify, before commit.
    i4a = submit(1)
    pending4a = current(i4a, 'reviewer2', 'listPending')
    req_a4a = snapshot(pending4a)
    snap4a_initial = app_snapshot(i4a)
    try:
        def revoke_checker(tl):
            db("DELETE FROM sys_user_role WHERE user_id=43 AND role_id=2")
            tl.append({'event': 'role_revoked', 'ts_ms': now_ms(), 'user_id': 43, 'role_id': 2})
            return app_snapshot(i4a)

        resp_a4a, tl4a, _ = run_paused_ownership('reviewer2', f'claim/{i4a}', req_a4a, revoke_checker)
        snap4a_after = app_snapshot(i4a)
        assert resp_a4a['code'] != 0 and '无权领取' in resp_a4a['msg'], resp_a4a
        assert snap4a_after == snap4a_initial
        assert op_exists(req_a4a['requestId']) == 0
    finally:
        db("INSERT IGNORE INTO sys_user_role(user_id, role_id) VALUES(43, 2)")
    finish_app(i4a, 'reviewer2')
    cases['a2_4a_claim_role_revoked'] = {
        'app_id': i4a, 'a_response': resp_a4a, 'before': snap4a_initial,
        'after': snap4a_after, 'timeline': tl4a,
    }
    print(f"PASS A2-4a #{i4a}: revoked checker role rejected at commit; restored & finished", flush=True)

    # A2-4b: Actor reassign transfer role disabled after precheck+verify, before commit.
    i4b = submit(1)
    claimed4b = claim(i4b, 'dispatcher')
    req_a4b = dict(snapshot(claimed4b), targetId=2)
    snap4b_initial = app_snapshot(i4b)
    try:
        def revoke_developer(tl):
            db("UPDATE sys_role SET status='1' WHERE role_id=46")
            tl.append({'event': 'transfer_role_disabled', 'ts_ms': now_ms(), 'role_id': 46})
            return app_snapshot(i4b)

        resp_a4b, tl4b, _ = run_paused_ownership('dispatcher', 'reassign', req_a4b, revoke_developer)
        snap4b_after = app_snapshot(i4b)
        assert resp_a4b['code'] != 0 and '无权重新分配' in resp_a4b['msg'], resp_a4b
        assert snap4b_after == snap4b_initial
        assert op_exists(req_a4b['requestId']) == 0
    finally:
        db("UPDATE sys_role SET status='0' WHERE role_id=46")
    finish_app(i4b, 'dispatcher')
    cases['a2_4b_transfer_role_revoked'] = {
        'app_id': i4b, 'a_response': resp_a4b, 'before': snap4b_initial,
        'after': snap4b_after, 'timeline': tl4b,
    }
    print(f"PASS A2-4b #{i4b}: revoked developer role rejected at commit; restored & finished", flush=True)

    # A2-5: App enters pending reconciliation (blocked_app) after precheck+verify, before commit.
    i5 = submit(1)
    claimed5 = claim(i5, 'reviewer')
    req_a5 = snapshot(claimed5)
    approve_data = {**snapshot(claimed5), '3': '超时触发对账'}
    approve_key = approve_data['requestId']

    def enter_reconciliation(tl):
        set_rule(approve_key, 'completeTask', {'mode': 'timeout_after_forward', 'once': True, 'sleep': 4.0})
        tl.append({'event': 'approve_timeout_start', 'ts_ms': now_ms(), 'approve_key': approve_key})
        pending_reply = call('reviewer', f'submit-check-form/{i5}/1/2', approve_data)
        assert_pending(pending_reply, approve_key)
        # Hold the recovery retry window deterministically until A's stale RELEASE resumes.
        db(f"UPDATE bdap_recovery SET due_at=timestampadd(second,15,now(3)) "
           f"WHERE request_id='{approve_key}' AND state='RETRY'")
        blocked = db(f"SELECT blocked_app FROM bdap_recovery WHERE request_id='{approve_key}'")
        assert blocked == str(i5), blocked
        tl.append({'event': 'app_blocked_for_recovery', 'ts_ms': now_ms(), 'blocked_app': int(blocked)})
        return app_snapshot(i5)

    try:
        resp_a5, tl5, snap5_blocked = run_paused_ownership('reviewer', f'release/{i5}', req_a5, enter_reconciliation)
    finally:
        db(f"UPDATE bdap_recovery SET due_at=now(3) WHERE request_id='{approve_key}' AND state='RETRY'")
    assert resp_a5['code'] != 0 and '对账' in resp_a5['msg'], resp_a5
    assert op_exists(req_a5['requestId']) == 0
    check_done(i5, approve_key, 'HISTORY_REPAIRED')
    snap5_final = app_snapshot(i5)
    assert snap5_final['status'] == 'c' and snap5_final['owner_id'] == 0
    cases['a2_5_pending_reconciliation'] = {
        'app_id': i5, 'a_response': resp_a5, 'blocked_snapshot': snap5_blocked,
        'final_snapshot': snap5_final, 'timeline': tl5,
    }
    print(f"PASS A2-5 #{i5}: blocked_app rejected stale RELEASE; recovery completed cleanly", flush=True)
    return cases


def run_a3():
    """A3: 4-way same-key concurrency, tampering/impersonation, engine-down replay, 10x 2-way claim races."""
    result = {}

    # A3-1 + A3-2 + A3-3 on one application across CLAIM, REASSIGN, RELEASE.
    i = submit(1)
    exec_id = current(i)['executionId']

    # 4-way concurrent CLAIM with identical requestId
    claim_req = snapshot(current(i, 'dispatcher', 'listPending'))
    claim_replies = race(*[('dispatcher', f'claim/{i}', claim_req)] * 4)
    assert all(r['code'] == 0 and r['data'] == i for r in claim_replies), claim_replies
    snap_claimed = app_snapshot(i)
    assert snap_claimed['version'] == 2 and snap_claimed['owner_id'] == 46 and snap_claimed['operations'] == 2

    # 4-way concurrent REASSIGN with identical requestId
    reassign_req = dict(snapshot(current(i, 'dispatcher', 'listProcessing')), targetId=2)
    reassign_replies = race(*[('dispatcher', 'reassign', reassign_req)] * 4)
    assert all(r['code'] == 0 and r['data'] == i for r in reassign_replies), reassign_replies
    snap_reassigned = app_snapshot(i)
    assert (snap_reassigned['version'] == 3 and snap_reassigned['owner_id'] == 2
            and snap_reassigned['comments'] == 2 and snap_reassigned['operations'] == 3)

    # 4-way concurrent RELEASE with identical requestId
    release_req = snapshot(current(i, 'reviewer', 'listProcessing'))
    release_replies = race(*[('reviewer', f'release/{i}', release_req)] * 4)
    assert all(r['code'] == 0 and r['data'] == i for r in release_replies), release_replies
    snap_released = app_snapshot(i)
    assert (snap_released['version'] == 4 and snap_released['owner_id'] == 0
            and snap_released['operations'] == 4)

    # A3-2 + A3-3: Make engine UNAVAILABLE (503), then replay committed requests & tampering attempts!
    set_rule(exec_id, 'searchInstanceStatus', {'mode': '503', 'once': False})
    try:
        before_calls = COUNTS_EXEC[(exec_id, 'searchInstanceStatus')]
        # Exact replays MUST succeed without calling engine!
        r_claim = call('dispatcher', f'claim/{i}', claim_req)
        r_reassign = call('dispatcher', 'reassign', reassign_req)
        r_release = call('reviewer', f'release/{i}', release_req)
        assert r_claim['code'] == 0 and r_claim['data'] == i, r_claim
        assert r_reassign['code'] == 0 and r_reassign['data'] == i, r_reassign
        assert r_release['code'] == 0 and r_release['data'] == i, r_release

        # Tampering / impersonation MUST be rejected without leaking appId and without calling engine!
        bad_user_claim = call('reviewer2', f'claim/{i}', claim_req)
        bad_target = call('dispatcher', 'reassign', dict(reassign_req, targetId=43))
        bad_user_reassign = call('reviewer', 'reassign', reassign_req)
        bad_user_release = call('dispatcher', f'release/{i}', release_req)
        for bad in (bad_user_claim, bad_target, bad_user_reassign, bad_user_release):
            assert bad['code'] != 0 and '操作号' in bad['msg'], bad
            assert bad.get('data') is None, bad

        after_calls = COUNTS_EXEC[(exec_id, 'searchInstanceStatus')]
        assert after_calls == before_calls, (before_calls, after_calls)
        assert app_snapshot(i) == snap_released
    finally:
        del_rule(exec_id, 'searchInstanceStatus')

    finish_app(i, 'reviewer')
    result['same_key_and_replay'] = {
        'app_id': i,
        'execution_id': exec_id,
        'claim_4way_ok': len(claim_replies),
        'reassign_4way_ok': len(reassign_replies),
        'release_4way_ok': len(release_replies),
        'engine_calls_during_replay_and_tamper': after_calls - before_calls,
        'snapshots': {'claimed': snap_claimed, 'reassigned': snap_reassigned, 'released': snap_released},
        'tamper_rejections': {
            'different_user_claim': bad_user_claim['msg'],
            'modified_target_reassign': bad_target['msg'],
            'different_user_reassign': bad_user_reassign['msg'],
            'different_user_release': bad_user_release['msg'],
        },
    }
    print(f"PASS A3-1/2/3 #{i}: 4-way same-key OK, engine-down replay 0 calls, tamper denied", flush=True)

    # A3-4: 10 rounds of 2-way competing claims with DIFFERENT requestIds.
    races = []
    for r in range(1, 11):
        rid = submit(1)
        row = current(rid)
        req1 = snapshot(row)
        req2 = snapshot(row)
        res = race(('reviewer', f'claim/{rid}', req1), ('reviewer2', f'claim/{rid}', req2))
        assert sorted(x['code'] == 0 for x in res) == [False, True], res
        winner_idx = 0 if res[0]['code'] == 0 else 1
        winner = ('reviewer', 'reviewer2')[winner_idx]
        loser_msg = res[1 - winner_idx]['msg']
        snap = app_snapshot(rid)
        assert snap['version'] == 2 and snap['owner_id'] == (2, 43)[winner_idx] and snap['operations'] == 2
        assert op_exists((req1, req2)[1 - winner_idx]['requestId']) == 0
        finish_app(rid, winner)
        races.append({'round': r, 'app_id': rid, 'winner': winner, 'loser_msg': loser_msg})

    result['two_way_claim_races'] = races
    print(f"PASS A3-4: 10/10 different-key 2-way claim races strictly 1 winner", flush=True)
    return result


def run_a4():
    """A4: Engine timeout, 503, completed task, mismatched task, and mixed batch claimAll."""
    result = {}

    # A4-1: Timeout on CLAIM
    i1 = submit(1)
    exec1 = current(i1)['executionId']
    before1 = app_snapshot(i1)
    req1 = snapshot(current(i1, 'reviewer', 'listPending'))
    set_rule(exec1, 'searchInstanceStatus', {'mode': 'timeout_before_forward', 'once': True, 'sleep': 4.0})
    try:
        r_timeout = call('reviewer', f'claim/{i1}', req1)
    finally:
        del_rule(exec1, 'searchInstanceStatus')
    assert r_timeout['code'] != 0, r_timeout
    assert app_snapshot(i1) == before1 and op_exists(req1['requestId']) == 0
    # Retry same requestId now succeeds!
    r_retry1 = call('reviewer', f'claim/{i1}', req1)
    assert r_retry1['code'] == 0 and r_retry1['data'] == i1, r_retry1
    finish_app(i1, 'reviewer')
    result['a4_1_timeout'] = {'app_id': i1, 'fault_resp': r_timeout['msg'], 'retry_code': r_retry1['code']}
    print(f"PASS A4-1 #{i1}: searchInstanceStatus timeout left DB untouched; retry succeeded", flush=True)

    # A4-2: HTTP 503 on CLAIM, RELEASE, REASSIGN
    i2 = submit(1)
    exec2 = current(i2)['executionId']
    before2 = app_snapshot(i2)
    req2 = snapshot(current(i2, 'dispatcher', 'listPending'))
    set_rule(exec2, 'searchInstanceStatus', {'mode': '503', 'once': True})
    r_503 = call('dispatcher', f'claim/{i2}', req2)
    assert r_503['code'] != 0 and app_snapshot(i2) == before2 and op_exists(req2['requestId']) == 0
    assert call('dispatcher', f'claim/{i2}', req2)['code'] == 0
    # 503 on REASSIGN
    before2_re = app_snapshot(i2)
    req2_re = dict(snapshot(current(i2, 'dispatcher', 'listProcessing')), targetId=2)
    set_rule(exec2, 'searchInstanceStatus', {'mode': '503', 'once': True})
    r_503_re = call('dispatcher', 'reassign', req2_re)
    assert r_503_re['code'] != 0 and app_snapshot(i2) == before2_re and op_exists(req2_re['requestId']) == 0
    # 503 on RELEASE
    req2_rel = snapshot(current(i2, 'dispatcher', 'listProcessing'))
    set_rule(exec2, 'searchInstanceStatus', {'mode': '503', 'once': True})
    r_503_rel = call('dispatcher', f'release/{i2}', req2_rel)
    assert r_503_rel['code'] != 0 and app_snapshot(i2) == before2_re and op_exists(req2_rel['requestId']) == 0
    finish_app(i2, 'dispatcher')
    result['a4_2_http_503'] = {
        'app_id': i2, 'claim_503': r_503['msg'], 'reassign_503': r_503_re['msg'], 'release_503': r_503_rel['msg'],
    }
    print(f"PASS A4-2 #{i2}: HTTP 503 on CLAIM/REASSIGN/RELEASE left zero orphans", flush=True)

    # A4-3 & A4-4: Engine reports completed, and engine reports mismatched taskId / assignee
    i3 = submit(1)
    exec3 = current(i3)['executionId']
    before3 = app_snapshot(i3)
    req3_comp = snapshot(current(i3, 'reviewer', 'listPending'))
    set_rule(exec3, 'searchInstanceStatus', {
        'mode': 'mutate_data', 'once': True,
        'mutator': lambda d: (d.update({'completed': True}), d.pop('taskId', None)),
    })
    r_comp = call('reviewer', f'claim/{i3}', req3_comp)
    assert r_comp['code'] != 0 and '任务已变更' in r_comp['msg'], r_comp
    assert app_snapshot(i3) == before3 and op_exists(req3_comp['requestId']) == 0

    req3_mis = snapshot(current(i3, 'reviewer', 'listPending'))
    set_rule(exec3, 'searchInstanceStatus', {
        'mode': 'mutate_data', 'once': True,
        'mutator': lambda d: d.update({'taskId': 'mismatch-task-id'}),
    })
    r_mis = call('reviewer', f'claim/{i3}', req3_mis)
    assert r_mis['code'] != 0 and '任务已变更' in r_mis['msg'], r_mis
    assert app_snapshot(i3) == before3 and op_exists(req3_mis['requestId']) == 0

    req3_role = snapshot(current(i3, 'reviewer', 'listPending'))
    set_rule(exec3, 'searchInstanceStatus', {
        'mode': 'mutate_data', 'once': True,
        'mutator': lambda d: d.update({'assignee': 'lead'}),
    })
    r_role = call('reviewer', f'claim/{i3}', req3_role)
    assert r_role['code'] != 0 and '任务已变更' in r_role['msg'], r_role
    assert app_snapshot(i3) == before3 and op_exists(req3_role['requestId']) == 0
    finish_app(i3, 'reviewer')
    result['a4_3_4_engine_mismatch'] = {
        'app_id': i3, 'completed_msg': r_comp['msg'], 'task_mismatch_msg': r_mis['msg'], 'role_mismatch_msg': r_role['msg'],
    }
    print(f"PASS A4-3/4 #{i3}: engine completed / taskId mismatch / role mismatch rejected cleanly", flush=True)

    # A4-4b: Instance ID mismatch, partial contradiction, and missing instance fields across CLAIM/REASSIGN/RELEASE
    ref_app = submit(1)
    other_exec = current(ref_app)['executionId']
    i_inst = submit(1)
    exec_inst = current(i_inst)['executionId']
    assert exec_inst != other_exec
    inst_records = []

    def assert_rejected_and_untouched(label, user, path, req_data, mutator):
        before_snap = app_snapshot(i_inst)
        set_rule(exec_inst, 'searchInstanceStatus', {'mode': 'mutate_data', 'once': True, 'mutator': mutator})
        resp = call(user, path, req_data)
        after_snap = app_snapshot(i_inst)
        assert resp['code'] != 0 and '任务已变更' in resp['msg'], (label, resp)
        assert after_snap == before_snap, (label, before_snap, after_snap)
        assert op_exists(req_data['requestId']) == 0, (label, req_data['requestId'])
        inst_records.append({
            'case': label, 'app_id': i_inst, 'expected_exec': exec_inst,
            'other_exec': other_exec, 'msg': resp['msg'], 'before': before_snap, 'after': after_snap,
        })

    # 1) CLAIM: both wrong, exec-only wrong, proc-only wrong, missing exec, missing proc -> then same-key retry + replay
    req_iclaim = snapshot(current(i_inst, 'dispatcher', 'listPending'))
    assert_rejected_and_untouched(
        'claim_both_wrong', 'dispatcher', f'claim/{i_inst}', req_iclaim,
        lambda d: d.update({'executionId': other_exec, 'processInstanceId': other_exec}),
    )
    assert_rejected_and_untouched(
        'claim_exec_only_wrong', 'dispatcher', f'claim/{i_inst}', req_iclaim,
        lambda d: d.update({'executionId': other_exec}),
    )
    assert_rejected_and_untouched(
        'claim_proc_only_wrong', 'dispatcher', f'claim/{i_inst}', req_iclaim,
        lambda d: d.update({'processInstanceId': other_exec}),
    )
    assert_rejected_and_untouched(
        'claim_missing_exec', 'dispatcher', f'claim/{i_inst}', req_iclaim,
        lambda d: d.pop('executionId', None),
    )
    assert_rejected_and_untouched(
        'claim_missing_proc', 'dispatcher', f'claim/{i_inst}', req_iclaim,
        lambda d: d.pop('processInstanceId', None),
    )
    # Clear fault: same requestId retry succeeds once, replay skips engine!
    assert call('dispatcher', f'claim/{i_inst}', req_iclaim)['code'] == 0
    calls_before_replay = COUNTS_EXEC[(exec_inst, 'searchInstanceStatus')]
    assert call('dispatcher', f'claim/{i_inst}', req_iclaim)['code'] == 0
    assert COUNTS_EXEC[(exec_inst, 'searchInstanceStatus')] == calls_before_replay
    snap_after_iclaim = app_snapshot(i_inst)
    assert snap_after_iclaim['version'] == 2 and snap_after_iclaim['owner_id'] == 46 and snap_after_iclaim['operations'] == 2

    # 2) REASSIGN: both wrong + proc-only wrong -> then same-key retry + replay
    req_ireassign = dict(snapshot(current(i_inst, 'dispatcher', 'listProcessing')), targetId=2)
    assert_rejected_and_untouched(
        'reassign_both_wrong', 'dispatcher', 'reassign', req_ireassign,
        lambda d: d.update({'executionId': other_exec, 'processInstanceId': other_exec}),
    )
    assert_rejected_and_untouched(
        'reassign_proc_only_wrong', 'dispatcher', 'reassign', req_ireassign,
        lambda d: d.update({'processInstanceId': other_exec}),
    )
    assert call('dispatcher', 'reassign', req_ireassign)['code'] == 0
    calls_before_replay = COUNTS_EXEC[(exec_inst, 'searchInstanceStatus')]
    assert call('dispatcher', 'reassign', req_ireassign)['code'] == 0
    assert COUNTS_EXEC[(exec_inst, 'searchInstanceStatus')] == calls_before_replay
    snap_after_ireassign = app_snapshot(i_inst)
    assert (snap_after_ireassign['version'] == 3 and snap_after_ireassign['owner_id'] == 2
            and snap_after_ireassign['comments'] == 2 and snap_after_ireassign['operations'] == 3)

    # 3) RELEASE: both wrong + missing proc -> then same-key retry + replay
    req_irelease = snapshot(current(i_inst, 'reviewer', 'listProcessing'))
    assert_rejected_and_untouched(
        'release_both_wrong', 'reviewer', f'release/{i_inst}', req_irelease,
        lambda d: d.update({'executionId': other_exec, 'processInstanceId': other_exec}),
    )
    assert_rejected_and_untouched(
        'release_missing_proc', 'reviewer', f'release/{i_inst}', req_irelease,
        lambda d: d.pop('processInstanceId', None),
    )
    assert call('reviewer', f'release/{i_inst}', req_irelease)['code'] == 0
    calls_before_replay = COUNTS_EXEC[(exec_inst, 'searchInstanceStatus')]
    assert call('reviewer', f'release/{i_inst}', req_irelease)['code'] == 0
    assert COUNTS_EXEC[(exec_inst, 'searchInstanceStatus')] == calls_before_replay
    snap_after_irelease = app_snapshot(i_inst)
    assert (snap_after_irelease['version'] == 4 and snap_after_irelease['owner_id'] == 0
            and snap_after_irelease['operations'] == 4)

    finish_app(i_inst, 'reviewer')
    result['a4_4b_instance_identity'] = {
        'app_id': i_inst,
        'reference_app_id': ref_app,
        'other_exec': other_exec,
        'rejected_cases': inst_records,
    }
    print(f"PASS A4-4b #{i_inst}: instance mismatch/contradiction/missing rejected across CLAIM/REASSIGN/RELEASE; same-key retry & fast replay OK", flush=True)

    # A4-5: Mixed batch claimAll — one item fails 503, one item succeeds independently!
    a, b = submit(1), submit(1)
    exec_a = current(a)['executionId']
    exec_b = current(b)['executionId']
    before_a = app_snapshot(a)
    snap_a = snapshot(current(a, 'reviewer', 'listPending'))
    snap_b = snapshot(current(b, 'reviewer', 'listPending'))
    set_rule(exec_a, 'searchInstanceStatus', {'mode': '503', 'once': True})
    batch_res = call('reviewer', 'claimAll', json=[snap_a, snap_b])
    assert batch_res['code'] != 0, batch_res
    states = {it['appId']: it['state'] for it in batch_res['items']}
    assert states == {a: 'UNKNOWN', b: 'DONE'}, batch_res
    assert app_snapshot(a) == before_a and op_exists(snap_a['requestId']) == 0
    snap_b_after = app_snapshot(b)
    assert snap_b_after['version'] == 2 and snap_b_after['owner_id'] == 2 and snap_b_after['inbox_live'] == 1

    # Retry same batch with identical requestIds: b skips engine (idempotent), a now succeeds!
    b_calls_before = COUNTS_EXEC[(exec_b, 'searchInstanceStatus')]
    batch_retry = call('reviewer', 'claimAll', json=[snap_a, snap_b])
    assert batch_retry['code'] == 0, batch_retry
    assert {it['appId']: it['state'] for it in batch_retry['items']} == {a: 'DONE', b: 'DONE'}
    assert COUNTS_EXEC[(exec_b, 'searchInstanceStatus')] == b_calls_before
    assert app_snapshot(a)['owner_id'] == 2 and app_snapshot(a)['version'] == 2
    finish_app(a, 'reviewer')
    finish_app(b, 'reviewer')
    result['a4_5_mixed_batch_claim'] = {
        'fail_app_id': a, 'ok_app_id': b,
        'first_items': batch_res['items'],
        'retry_items': batch_retry['items'],
        'b_extra_engine_calls_on_retry': COUNTS_EXEC[(exec_b, 'searchInstanceStatus')] - b_calls_before,
    }
    print(f"PASS A4-5 #{a},#{b}: batch claimAll isolated 503 failure; retry idempotent & succeeded", flush=True)

    # A4-5b: Mixed batch claimAll — one item has mismatched instance ID (REJECTED), one item succeeds (DONE)!
    c, d = submit(1), submit(1)
    exec_c = current(c)['executionId']
    exec_d = current(d)['executionId']
    before_c = app_snapshot(c)
    snap_c = snapshot(current(c, 'reviewer', 'listPending'))
    snap_d = snapshot(current(d, 'reviewer', 'listPending'))
    set_rule(exec_c, 'searchInstanceStatus', {
        'mode': 'mutate_data', 'once': True,
        'mutator': lambda data: data.update({'executionId': other_exec, 'processInstanceId': other_exec}),
    })
    batch_inst = call('reviewer', 'claimAll', json=[snap_c, snap_d])
    assert batch_inst['code'] != 0, batch_inst
    assert {it['appId']: it['state'] for it in batch_inst['items']} == {c: 'REJECTED', d: 'DONE'}, batch_inst
    assert app_snapshot(c) == before_c and op_exists(snap_c['requestId']) == 0
    assert app_snapshot(d)['version'] == 2 and app_snapshot(d)['owner_id'] == 2

    d_calls_before = COUNTS_EXEC[(exec_d, 'searchInstanceStatus')]
    batch_inst_retry = call('reviewer', 'claimAll', json=[snap_c, snap_d])
    assert batch_inst_retry['code'] == 0, batch_inst_retry
    assert {it['appId']: it['state'] for it in batch_inst_retry['items']} == {c: 'DONE', d: 'DONE'}
    assert COUNTS_EXEC[(exec_d, 'searchInstanceStatus')] == d_calls_before
    assert app_snapshot(c)['version'] == 2 and app_snapshot(c)['owner_id'] == 2
    finish_app(c, 'reviewer')
    finish_app(d, 'reviewer')
    finish_app(ref_app, 'reviewer')
    result['a4_5b_mixed_batch_instance_mismatch'] = {
        'fail_app_id': c, 'ok_app_id': d,
        'first_items': batch_inst['items'],
        'retry_items': batch_inst_retry['items'],
        'd_extra_engine_calls_on_retry': COUNTS_EXEC[(exec_d, 'searchInstanceStatus')] - d_calls_before,
    }
    print(f"PASS A4-5b #{c},#{d}: batch claimAll isolated instance mismatch (REJECTED/DONE); retry OK", flush=True)
    return result


def run_a5():
    """A5: Inject bdap_inbox write failure during REASSIGN, verify full rollback, then retry cleanly."""
    i = submit(1)
    claimed = claim(i, 'dispatcher')
    before = app_snapshot(i)
    assert before['version'] == 2 and before['owner_id'] == 46 and before['comments'] == 1
    assert card('dispatcher', i) is not None and card('reviewer', i) is None

    req = dict(snapshot(claimed), targetId=2)
    trigger = 'test_a5_inbox_' + req['requestId'].replace('-', '')[:12]
    db(f"""DELIMITER $$
CREATE TRIGGER {trigger} BEFORE INSERT ON bdap_inbox FOR EACH ROW
BEGIN
  IF NEW.app_id={i} AND NEW.app_version=3 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='injected A5 reassign inbox failure';
  END IF;
END$$
DELIMITER ;""")
    try:
        fail_resp = call('dispatcher', 'reassign', req)
        assert fail_resp['code'] != 0, fail_resp
        after_fail = app_snapshot(i)
        assert after_fail == before, (before, after_fail)
        assert op_exists(req['requestId']) == 0
        assert card('dispatcher', i) is not None and card('reviewer', i) is None
    finally:
        db(f'DROP TRIGGER IF EXISTS {trigger}')

    # Retry with exact same requestId, then replay once more -> committed strictly once!
    ok_resp1 = call('dispatcher', 'reassign', req)
    ok_resp2 = call('dispatcher', 'reassign', req)
    assert ok_resp1['code'] == 0 and ok_resp1['data'] == i, ok_resp1
    assert ok_resp2['code'] == 0 and ok_resp2['data'] == i, ok_resp2
    after_ok = app_snapshot(i)
    assert after_ok['version'] == 3 and after_ok['owner_id'] == 2 and after_ok['comments'] == 2
    assert after_ok['operations'] == 3 and after_ok['inbox_live'] == 1
    assert card('reviewer', i) is not None and card('dispatcher', i) is None
    finish_app(i, 'reviewer')
    print(f"PASS A5 #{i}: inbox failure rolled back owner/version/comment/op/inbox; retry committed once", flush=True)
    return {
        'app_id': i,
        'before': before,
        'fail_resp': fail_resp['msg'],
        'after_fail': after_fail,
        'after_retry': after_ok,
    }


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--baseline-a1', action='store_true', help='Run A1 against unmodified baseline expecting lock conflicts')
    parser.add_argument('--rounds', type=int, default=10, help='A1 rounds per action (default 10 => 30 probes)')
    parser.add_argument('--out', type=str, default=None, help='Optional JSON path to save raw evidence')
    args = parser.parse_args()

    assert local.listening(8082) and local.listening(18083), 'Local app (8082) and workflow engine (18083) must be running'
    login_all()

    report = {'timestamp': time.strftime('%Y-%m-%dT%H:%M:%S'), 'baseline_mode': args.baseline_a1}
    with servers(enable_barrier=not args.baseline_a1):
        if args.baseline_a1:
            report['A1'] = run_a1(rounds=args.rounds, expect_conflict=True)
        else:
            report['A1'] = run_a1(rounds=args.rounds, expect_conflict=False)
            report['A2'] = run_a2()
            report['A3'] = run_a3()
            report['A4'] = run_a4()
            report['A5'] = run_a5()

    if args.out:
        out_path = Path(args.out)
        out_path.parent.mkdir(parents=True, exist_ok=True)
        out_path.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding='utf-8')
        print('Saved raw evidence to', out_path, flush=True)
    print('PASS verify_short_tx', flush=True)


if __name__ == '__main__':
    main()
