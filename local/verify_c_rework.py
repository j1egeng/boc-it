"""Batch C rework verification (C-R1 fresh DB & legacy upgrade; C-R2 persistent index rollback & switches).

Uses strictly isolated temporary ASCII data directories (BOCIT_DATA_DIR) and fictional rows only.
Never touches the daily demo database under .local/.
"""
import argparse
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import requests

ROOT = Path(__file__).resolve().parents[1]
OUT_DIR = ROOT / 'docs' / 'approval' / 'round2' / 'c-rework'


def run_cmd(cmd, env, label):
    print(f'>>> [{label}] ' + ' '.join(cmd), flush=True)
    p = subprocess.run(
        cmd,
        cwd=ROOT,
        env=env,
        capture_output=True,
        text=True,
        encoding='utf-8',
        errors='replace',
    )
    out = (p.stdout or '') + (p.stderr or '')
    for line in out.splitlines():
        print('    ' + line, flush=True)
    if p.returncode != 0:
        raise RuntimeError(f'{label} failed with exit code {p.returncode}')
    return out


def query_sql(data_dir, query, db=None):
    port = int((data_dir / 'mysql.port').read_text(encoding='utf-8').strip())
    pwd = (data_dir / 'root.key').read_text(encoding='utf-8').strip()
    cmd = ['mysql', '--no-defaults', '-h127.0.0.1', f'-P{port}', '-uroot', '--default-character-set=utf8mb4', '-BN']
    if db:
        cmd.append(db)
    p = subprocess.run(cmd, input=query.encode('utf-8'), capture_output=True, env=dict(os.environ, MYSQL_PWD=pwd))
    if p.returncode != 0:
        raise RuntimeError(p.stderr.decode('utf-8', 'replace')[:500])
    return p.stdout.decode('utf-8', 'replace').strip()


def inspect_db(data_dir):
    idx_rows = query_sql(
        data_dir,
        "SELECT TABLE_NAME, INDEX_NAME, IS_VISIBLE, GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX) "
        "FROM information_schema.STATISTICS "
        "WHERE TABLE_SCHEMA='bocit_local' AND TABLE_NAME IN ('bdap_app','bdap_comment') "
        "  AND INDEX_NAME LIKE 'ix_%' "
        "GROUP BY TABLE_NAME, INDEX_NAME, IS_VISIBLE "
        "ORDER BY TABLE_NAME, INDEX_NAME",
    )
    indexes = {}
    for line in filter(None, idx_rows.splitlines()):
        tbl, name, vis, cols = line.split('\t')
        indexes[f'{tbl}.{name}'] = {'visible': vis, 'columns': cols}
    cols = query_sql(
        data_dir,
        "SELECT COLUMN_NAME FROM information_schema.COLUMNS "
        "WHERE TABLE_SCHEMA='bocit_local' AND TABLE_NAME='bdap_app' "
        "  AND COLUMN_NAME IN ('owner_id','task_id') ORDER BY COLUMN_NAME",
    ).splitlines()
    policy = query_sql(
        data_dir,
        "SELECT mode FROM bdap_index_policy WHERE policy_key='task_list'",
        'bocit_local',
    )
    app_count = int(query_sql(data_dir, "SELECT COUNT(*) FROM bdap_app", 'bocit_local'))
    comment_count = int(query_sql(data_dir, "SELECT COUNT(*) FROM bdap_comment", 'bocit_local'))
    return {
        'columns': cols,
        'policy': policy,
        'app_count': app_count,
        'comment_count': comment_count,
        'indexes': indexes,
    }


def check_http_lists():
    s = requests.Session()
    s.trust_env = False
    r = s.post('http://127.0.0.1:8082/it/login', data=dict(username='reviewer', password='BocitDemo8!', rememberMe='false'), timeout=20)
    assert r.json()['code'] == 0, r.text[:200]
    totals = {}
    for kind in ('Pending', 'Processing', 'Processed'):
        resp = s.post(
            f'http://127.0.0.1:8082/it/bdap/bdapApp/list{kind}',
            data=dict(pageNum=1, pageSize=20, orderByColumn='submittedTime', isAsc='desc'),
            timeout=20,
        )
        resp.raise_for_status()
        body = resp.json()
        assert body.get('code') == 0 and isinstance(body.get('rows'), list), (kind, body)
        totals[kind] = body['total']
    s.close()
    return totals


def assert_c3_indexes(snap):
    assert snap['columns'] == ['owner_id', 'task_id'], snap
    assert snap['policy'] == 'c3', snap
    idxs = snap['indexes']
    assert 'bdap_app.ix_app_pending_c' in idxs and idxs['bdap_app.ix_app_pending_c']['visible'] == 'YES', idxs
    assert idxs['bdap_app.ix_app_pending_c']['columns'] == 'assign_group,status,owner,assignee,submitted_time,id,app_created_by', idxs
    assert 'bdap_app.ix_app_processing_c' in idxs and idxs['bdap_app.ix_app_processing_c']['visible'] == 'YES', idxs
    assert idxs['bdap_app.ix_app_processing_c']['columns'] == 'owner_id,status,assign_group,submitted_time,id,assignee', idxs
    assert 'bdap_app.ix_app_pending' not in idxs, idxs
    assert 'bdap_comment.ix_comment_review' in idxs and idxs['bdap_comment.ix_comment_review']['visible'] == 'YES', idxs


def assert_baseline_indexes(snap):
    assert snap['columns'] == ['owner_id', 'task_id'], snap
    assert snap['policy'] == 'baseline', snap
    idxs = snap['indexes']
    assert 'bdap_app.ix_app_pending' in idxs and idxs['bdap_app.ix_app_pending']['visible'] == 'YES', idxs
    assert idxs['bdap_app.ix_app_pending']['columns'] == 'assign_group,assignee,owner,submitted_time,id,app_created_by', idxs
    assert 'bdap_app.ix_app_pending_c' not in idxs, idxs
    assert 'bdap_app.ix_app_processing_c' not in idxs, idxs
    assert 'bdap_comment.ix_comment_review' in idxs and idxs['bdap_comment.ix_comment_review']['visible'] == 'YES', idxs


def make_env(data_dir):
    env = dict(os.environ)
    env['BOCIT_DATA_DIR'] = str(data_dir)
    env.pop('BOCIT_INDEX_POLICY', None)
    return env


def test_fresh_normal_and_repeat(base_tmp):
    d1 = base_tmp / 'fresh1'
    env = make_env(d1)
    result = {}
    try:
        run_cmd([sys.executable, '-X', 'utf8', 'local/run.py'], env, 'C-R1 fresh1 normal first boot')
        s1 = inspect_db(d1)
        assert_c3_indexes(s1)
        s1['http_totals'] = check_http_lists()
        result['first_boot'] = s1
        run_cmd([sys.executable, '-X', 'utf8', 'local/run.py', '--stop'], env, 'fresh1 stop #1')

        run_cmd([sys.executable, '-X', 'utf8', 'local/run.py'], env, 'C-R1 fresh1 repeat restart')
        s2 = inspect_db(d1)
        assert_c3_indexes(s2)
        assert s2['app_count'] == s1['app_count'] and s2['comment_count'] == s1['comment_count']
        result['repeat_restart'] = s2
    finally:
        subprocess.run([sys.executable, '-X', 'utf8', 'local/run.py', '--stop'], cwd=ROOT, env=env)
    print('PASS C-R1 fresh DB #1 (normal first boot + idempotent repeat restart)', flush=True)
    return result


def test_fresh_b1_and_rollback_persistence(base_tmp):
    d2 = base_tmp / 'fresh2'
    env = make_env(d2)
    result = {}
    try:
        # 1. Fresh DB #2 first boot in --b1-test mode (exact repro of independent acceptance failure)
        run_cmd([sys.executable, '-X', 'utf8', 'local/run.py', '--b1-test'], env, 'C-R1 fresh2 --b1-test first boot')
        s0 = inspect_db(d2)
        assert_c3_indexes(s0)
        # Insert a fictional in-flight app row to verify row & in-flight preservation across rollback & restarts
        query_sql(
            d2,
            "INSERT INTO bdap_app(version,biz_id,workflow_id,execution_id,ref_no,assignee_id,status,"
            "submitted_time,submitted_dep,app_created_by,app_created_time,assignee,assign_group,task,task_id) "
            "VALUES (1,1,'it-COMMON','crework-inflight-1','CR-INFLIGHT-001',1,'p',NOW(),101,1,NOW(),'checker','ITD','usertask2','tc-inflight-1')",
            'bocit_local',
        )
        s_before = inspect_db(d2)
        assert_c3_indexes(s_before)
        expected_apps = s_before['app_count']
        expected_comments = s_before['comment_count']
        result['before_rollback'] = s_before

        # 2. Execute docs/approval/round2/c/rollback-indexes.sql directly against bocit_local
        rollback_sql = (ROOT / 'docs/approval/round2/c/rollback-indexes.sql').read_text(encoding='utf-8')
        query_sql(d2, rollback_sql, 'bocit_local')
        s_after_sql = inspect_db(d2)
        assert_baseline_indexes(s_after_sql)
        assert s_after_sql['app_count'] == expected_apps and s_after_sql['comment_count'] == expected_comments
        result['after_rollback_sql'] = s_after_sql

        # 3. Stop and perform TWO consecutive normal restarts -> rollback MUST persist!
        run_cmd([sys.executable, '-X', 'utf8', 'local/run.py', '--stop'], env, 'fresh2 stop before restart #1')
        run_cmd([sys.executable, '-X', 'utf8', 'local/run.py'], env, 'C-R2 restart #1 after rollback')
        s_r1 = inspect_db(d2)
        assert_baseline_indexes(s_r1)
        assert s_r1['app_count'] == expected_apps and s_r1['comment_count'] == expected_comments
        s_r1['http_totals'] = check_http_lists()
        result['after_restart_1'] = s_r1

        run_cmd([sys.executable, '-X', 'utf8', 'local/run.py', '--stop'], env, 'fresh2 stop before restart #2')
        run_cmd([sys.executable, '-X', 'utf8', 'local/run.py'], env, 'C-R2 restart #2 after rollback')
        s_r2 = inspect_db(d2)
        assert_baseline_indexes(s_r2)
        assert s_r2['app_count'] == expected_apps and s_r2['comment_count'] == expected_comments
        result['after_restart_2'] = s_r2

        # 4. Orthogonal SQL switch (--deferred-join=false) does NOT alter persisted baseline index policy
        run_cmd([sys.executable, '-X', 'utf8', 'local/run.py', '--stop'], env, 'fresh2 stop before sql-off')
        run_cmd([sys.executable, '-X', 'utf8', 'local/run.py', '--deferred-join=false'], env, 'C-R2 SQL off + baseline indexes')
        s_sqloff = inspect_db(d2)
        assert_baseline_indexes(s_sqloff)
        s_sqloff['http_totals'] = check_http_lists()
        result['sql_off_baseline'] = s_sqloff

        # 5. Re-enable C3 explicitly (--index-policy=c3) and confirm persistence on next normal restart
        run_cmd([sys.executable, '-X', 'utf8', 'local/run.py', '--stop'], env, 'fresh2 stop before re-enable c3')
        run_cmd([sys.executable, '-X', 'utf8', 'local/run.py', '--index-policy=c3'], env, 'C-R2 re-enable --index-policy=c3')
        s_reenable = inspect_db(d2)
        assert_c3_indexes(s_reenable)
        assert s_reenable['app_count'] == expected_apps and s_reenable['comment_count'] == expected_comments
        result['after_reenable_c3'] = s_reenable

        run_cmd([sys.executable, '-X', 'utf8', 'local/run.py', '--stop'], env, 'fresh2 stop before c3 persistence restart')
        run_cmd([sys.executable, '-X', 'utf8', 'local/run.py'], env, 'C-R2 normal restart after re-enable c3')
        s_c3_persist = inspect_db(d2)
        assert_c3_indexes(s_c3_persist)
        assert s_c3_persist['app_count'] == expected_apps and s_c3_persist['comment_count'] == expected_comments
        # Confirm fictional in-flight row untouched
        inflight = query_sql(d2, "SELECT ref_no, status, task_id FROM bdap_app WHERE ref_no='CR-INFLIGHT-001'", 'bocit_local')
        assert inflight == 'CR-INFLIGHT-001\tp\ttc-inflight-1', inflight
        result['after_c3_persist_restart'] = s_c3_persist
        result['inflight_preserved'] = inflight
    finally:
        subprocess.run([sys.executable, '-X', 'utf8', 'local/run.py', '--stop'], cwd=ROOT, env=env)
    print('PASS C-R1 fresh DB #2 (--b1-test) + C-R2 persistent rollback across 2 restarts + re-enable c3', flush=True)
    return result


def test_legacy_db_upgrade(base_tmp):
    d3 = base_tmp / 'legacy'
    env = make_env(d3)
    result = {}
    try:
        # Bootstrap ONLY pre-Phase-3 legacy schema (no owner_id, no task_id, Phase 2 ix_app_pending only)
        prep = (
            "import sys; sys.path.insert(0,'local'); import run as r; "
            "r.database(); r.ensure_task_indexes('bocit_local'); "
            "r.sql(\"INSERT INTO bdap_app(version,biz_id,workflow_id,execution_id,ref_no,assignee_id,status,"
            "submitted_time,submitted_dep,app_created_by,app_created_time,assignee,assign_group,task) "
            "VALUES (1,1,'local-review','legacy-exec-1','LEG-001',1,'p',NOW(),101,1,NOW(),'checker','ITD','usertask2')\", 'bocit_local')"
        )
        run_cmd([sys.executable, '-X', 'utf8', '-c', prep], env, 'C-R1 seed legacy DB without owner_id/task_id')
        legacy_cols = query_sql(
            d3,
            "SELECT COLUMN_NAME FROM information_schema.COLUMNS "
            "WHERE TABLE_SCHEMA='bocit_local' AND TABLE_NAME='bdap_app' AND COLUMN_NAME IN ('owner_id','task_id')",
        )
        assert legacy_cols == '', f'Legacy DB must start without owner_id/task_id, got {legacy_cols!r}'
        legacy_count = int(query_sql(d3, "SELECT COUNT(*) FROM bdap_app", 'bocit_local'))
        result['before_upgrade'] = {'columns': [], 'app_count': legacy_count}

        # Now start normally via local/run.py -> must upgrade losslessly without manual SQL
        run_cmd([sys.executable, '-X', 'utf8', 'local/run.py'], env, 'C-R1 legacy DB lossless upgrade')
        s_up = inspect_db(d3)
        assert_c3_indexes(s_up)
        assert s_up['app_count'] == legacy_count, (s_up['app_count'], legacy_count)
        leg_row = query_sql(d3, "SELECT ref_no, status FROM bdap_app WHERE ref_no='LEG-001'", 'bocit_local')
        assert leg_row == 'LEG-001\tp', leg_row
        s_up['legacy_row_preserved'] = leg_row
        result['after_upgrade'] = s_up
    finally:
        subprocess.run([sys.executable, '-X', 'utf8', 'local/run.py', '--stop'], cwd=ROOT, env=env)
    print('PASS C-R1 legacy DB lossless upgrade (missing owner_id/task_id + ix_app_pending -> c3)', flush=True)
    return result


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--out', default=str(OUT_DIR / 'c-r1-r2-verification.json'))
    args = parser.parse_args()

    # Use a short ASCII temp directory on the same drive so MySQL datadir needs no junction and leaves zero clutter.
    base_tmp = Path(tempfile.mkdtemp(prefix='bocit_c_rework_', dir=str(ROOT.anchor)))
    print('Isolated ASCII test root:', base_tmp, flush=True)
    report = {}
    try:
        report['fresh1_normal_and_repeat'] = test_fresh_normal_and_repeat(base_tmp)
        report['fresh2_b1test_and_rollback'] = test_fresh_b1_and_rollback_persistence(base_tmp)
        report['legacy_upgrade'] = test_legacy_db_upgrade(base_tmp)
    finally:
        shutil.rmtree(base_tmp, ignore_errors=True)

    out_path = Path(args.out)
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_text(json.dumps(report, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    print('PASS verify_c_rework all scenarios ->', out_path, flush=True)


if __name__ == '__main__':
    main()
