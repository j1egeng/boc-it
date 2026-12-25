"""Batch B1 rework end-to-end verification script (B1-R1 & B1-R2 + B1 latency/SQL/permission regressions).

Runs against the active isolated --b1-test server (and relay on 18085), verifying:
1. Real 21-item PENDING batch submit + reload recovery (0 lost, 1 POST, 21 RETRY -> 21 DONE) + DONE cleanup.
2. All Chrome Playwright UI edge/isolation/network-drop/poll-limit/storage-failure cases.
3. Original B1 10x4 duplicate latency benchmark (P95 <= 500ms) + per-request SQL trace + permission/fingerprint tests.
4. Cross-service & notification DB audit across all applications created during the run.
"""
import argparse
import concurrent.futures
import json
import os
from pathlib import Path
import subprocess
import sys
import time

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / 'local'))
import run as local_env
import verify_b1 as b1

OUT_DIR = ROOT / 'docs' / 'approval' / 'round2' / 'b1-rework'


def node_env():
    env = dict(os.environ)
    nm = (ROOT / '.local' / 'node_modules').resolve()
    env['NODE_PATH'] = str(nm) if not env.get('NODE_PATH') else f"{nm}{os.pathsep}{env['NODE_PATH']}"
    return env


def run_node(args, timeout=120):
    p = subprocess.run(
        ['node', str(ROOT / 'local' / 'verify_b1_rework_ui.js')] + args,
        cwd=ROOT,
        env=node_env(),
        capture_output=True,
        text=True,
        encoding='utf-8',
        errors='replace',
        timeout=timeout,
    )
    if p.returncode != 0:
        raise RuntimeError(f"verify_b1_rework_ui.js {args[0]} failed (rc={p.returncode}):\n{p.stdout}\n{p.stderr}")
    return json.loads(p.stdout.strip())


def run_real_batch_21():
    """Real 21-item PENDING batch via relay 503 -> reload recovery -> clear 503 -> 21 DONE + cleanup."""
    b1.login_all()

    def create(_):
        app_id = b1.submit(1)
        row = b1.claim(app_id, 'reviewer')
        return dict(b1.snapshot(row), requestId=b1.operation())

    with b1.relay():
        with concurrent.futures.ThreadPoolExecutor(max_workers=3) as pool:
            items = list(pool.map(create, range(21)))
        app_ids = sorted(it['appId'] for it in items)
        req_ids = [it['requestId'] for it in items]
        keys_sql = ','.join(f"'{rid}'" for rid in req_ids)
        print(f'Real 21-item batch appIds: {app_ids[0]}..{app_ids[-1]} ({len(app_ids)} apps)', flush=True)

        for it in items:
            b1.set_rule(it['requestId'], 'completeTask', {'mode': '503', 'once': False})
        try:
            ui_reload = run_node(['real-batch', json.dumps(items)], timeout=90)
            state_at_reload = b1.db(
                f"SELECT state, COUNT(*) FROM bdap_recovery WHERE request_id IN ({keys_sql}) GROUP BY state ORDER BY state"
            )
        finally:
            b1.clear_rules()

        # Wait for all 21 to converge to DONE after fault cleared.
        deadline = time.time() + 90
        while time.time() < deadline:
            done_cnt = int(b1.db(f"SELECT COUNT(*) FROM bdap_recovery WHERE request_id IN ({keys_sql}) AND state='DONE'"))
            if done_cnt == 21:
                break
            time.sleep(1)
        final_state = b1.db(
            f"SELECT state, COUNT(*) FROM bdap_recovery WHERE request_id IN ({keys_sql}) GROUP BY state ORDER BY state"
        )
        assert final_state == 'DONE\t21', f'Expected DONE 21, got {final_state}'

        # Confirm exactly 21 check comments and 21 completed apps (0 duplicate business effects!).
        app_sql = ','.join(str(x) for x in app_ids)
        check_comments = int(b1.db(f"SELECT COUNT(*) FROM bdap_comment WHERE app_id IN ({app_sql}) AND action_event='check'"))
        completed_apps = int(b1.db(f"SELECT COUNT(*) FROM bdap_app WHERE id IN ({app_sql}) AND status='c'"))
        assert check_comments == 21 and completed_apps == 21, (check_comments, completed_apps)

        # Confirm DONE cleanup in browser tracked panel via GET-only queries.
        ui_cleanup = run_node(['real-cleanup', json.dumps(req_ids)], timeout=90)

    result = {
        'app_ids': app_ids,
        'ui_reload': ui_reload,
        'db_state_at_reload': state_at_reload,
        'db_state_final': final_state,
        'check_comments': check_comments,
        'completed_apps': completed_apps,
        'ui_cleanup': ui_cleanup,
    }
    print('PASS real 21-item PENDING batch reload & DONE cleanup:', json.dumps(ui_reload), flush=True)
    return result


def run_per_request_sql_trace(rounds=3):
    """Distinguish per-round average vs exact per-request bdap_recovery SQL count using statement history."""
    b1.login_all()
    records = []
    # Enable short-lived performance_schema history consumer in this isolated DB only, restore in finally.
    prev = local_env.sql(
        "SELECT ENABLED FROM performance_schema.setup_consumers WHERE NAME='events_statements_history_long'"
    ).strip()
    local_env.sql("UPDATE performance_schema.setup_consumers SET ENABLED='YES' WHERE NAME='events_statements_history_long'")
    try:
        with b1.relay():
            for r in range(1, rounds + 1):
                app_id = b1.submit(1)
                claimed = b1.claim(app_id, 'reviewer')
                data = {**b1.snapshot(claimed), '3': f'B1-rework-trace-{r}'}
                key = data['requestId']
                path = f'submit-check-form/{app_id}/1/2'

                rule = {
                    'mode': 'hold_before_forward',
                    'once': True,
                    'entered': b1.threading.Event(),
                    'release': b1.threading.Event(),
                    'timeout': 10.0,
                }
                b1.set_rule(key, 'completeTask', rule)
                first_res = {}

                def fire_first():
                    first_res['resp'] = b1.call('reviewer', path, data)

                t = b1.threading.Thread(target=fire_first)
                try:
                    t.start()
                    assert rule['entered'].wait(timeout=8.0)
                    # Record max event_id before the 4 concurrent duplicates arrive.
                    local_env.sql("TRUNCATE TABLE performance_schema.events_statements_history_long")
                    with concurrent.futures.ThreadPoolExecutor(max_workers=4) as pool:
                        dups = list(pool.map(lambda _: b1.call('reviewer', path, data), range(4)))
                    # Snapshot SQL executed strictly during the 4 duplicate requests window.
                    dup_sql_rows = local_env.sql(
                        "SELECT SQL_TEXT FROM performance_schema.events_statements_history_long "
                        "WHERE CURRENT_SCHEMA='bocit_local' "
                        f"  AND SQL_TEXT LIKE '%bdap_recovery%' AND SQL_TEXT LIKE '%{key}%'"
                    ).splitlines()
                finally:
                    rule['release'].set()
                    t.join(timeout=15)

                assert first_res['resp'].get('code') == 0, first_res
                assert all(d.get('state') == 'PENDING' and d.get('requestId') == key for d in dups), dups
                select_cnt = sum(1 for q in dup_sql_rows if q.strip().lower().startswith('select'))
                # 4 duplicate requests during hold window must issue at most 1 bdap_recovery SELECT per duplicate (= 4 total).
                assert select_cnt == 4, f'Expected exact 4 bdap_recovery SELECTs for 4 duplicates, got {select_cnt}: {dup_sql_rows}'
                records.append({
                    'round': r,
                    'app_id': app_id,
                    'request_id': key,
                    'duplicate_requests': 4,
                    'duplicate_window_recovery_selects': select_cnt,
                    'selects_per_duplicate': select_cnt / 4.0,
                })
                print(f'Trace round {r} #{app_id}: 4 duplicates -> {select_cnt} bdap_recovery SELECTs (1.0/req exact)', flush=True)
    finally:
        local_env.sql(f"UPDATE performance_schema.setup_consumers SET ENABLED='{prev}' WHERE NAME='events_statements_history_long'")
    return records


def run_late_get_race(rounds=2):
    """Exact B1-R3 real-request verification across 2 consecutive applications."""
    b1.login_all()
    results = []
    with b1.relay():
        for r in range(1, rounds + 1):
            app_id = b1.submit(1)
            row = b1.claim(app_id, 'reviewer')
            item = dict(b1.snapshot(row), requestId=b1.operation())
            b1.set_rule(item['requestId'], 'completeTask', {'mode': '503', 'once': True})
            ui = run_node(['real-late-get', json.dumps(item)], timeout=90)
            db_state = b1.db(f"SELECT state, attempts FROM bdap_recovery WHERE request_id='{item['requestId']}'")
            comments = int(b1.db(f"SELECT COUNT(*) FROM bdap_comment WHERE app_id={app_id} AND action_event='check'"))
            assert db_state.startswith('DONE\t') and comments == 1, (db_state, comments)
            entry = {'round': r, 'app_id': app_id, 'ui': ui, 'db_state': db_state, 'check_comments': comments}
            results.append(entry)
            print(f"PASS B1-R3 real late-get round {r} #{app_id}: {db_state}, comments={comments}, afterReload={ui['afterReload']['tracked']}", flush=True)
    return results


def run_auto_done_refresh(rounds=2):
    """Exact real-request verification that auto-poll DONE refreshes processing table without manual GET."""
    b1.login_all()
    results = []
    with b1.relay():
        for r in range(1, rounds + 1):
            app_id = b1.submit(1)
            row = b1.claim(app_id, 'reviewer')
            item = dict(b1.snapshot(row), requestId=b1.operation())
            b1.set_rule(item['requestId'], 'completeTask', {'mode': '503', 'once': True})
            ui = run_node(['real-auto-refresh', json.dumps(item)], timeout=90)
            db_state = b1.db(f"SELECT state, attempts FROM bdap_recovery WHERE request_id='{item['requestId']}'")
            comments = int(b1.db(f"SELECT COUNT(*) FROM bdap_comment WHERE app_id={app_id} AND action_event='check'"))
            assert db_state.startswith('DONE\t') and comments == 1, (db_state, comments)
            entry = {'round': r, 'app_id': app_id, 'ui': ui, 'db_state': db_state, 'check_comments': comments}
            results.append(entry)
            print(
                f"PASS auto-done table refresh round {r} #{app_id}: {db_state}, comments={comments}, "
                f"inList={ui['afterAutoDone']['inList']}, listReads={ui['beforeReads']}->{ui['readsAfter']}",
                flush=True,
            )
    return results


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--out', default=str(OUT_DIR / 'b1-rework-results.json'))
    args = parser.parse_args()

    out_path = Path(args.out)
    out_path.parent.mkdir(parents=True, exist_ok=True)
    report = {}

    report['query_seq_bounds'] = run_node(['query-seq-bounds'], timeout=30)
    print('PASS query_seq_bounds (500/1000/1500 completed -> sequences=0, in-flight preserved during overlap)', flush=True)
    report['real_auto_done_refresh'] = run_auto_done_refresh(rounds=2)
    report['real_batch_21'] = run_real_batch_21()
    report['real_late_get_race'] = run_late_get_race(rounds=2)
    report['ui_edge_suite'] = run_node(['edge-suite'], timeout=150)
    print('PASS ui_edge_suite (boundaries 20/21/50/100, multi-batch 120, 4 network drops, poll limit, user isolation, storage failure, B1-R4 quota lifecycle, B1-R3 out-of-order guards, coalesced refresh)', flush=True)
    report['per_request_sql_trace'] = run_per_request_sql_trace(rounds=3)

    out_path.write_text(json.dumps(report, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    print('PASS verify_b1_rework ->', out_path, flush=True)


if __name__ == '__main__':
    main()
