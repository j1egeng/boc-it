"""Batch C controlled & falsifiable query/index experiment harness (C0, C1, C2, C3).

Completely isolated from Phase 2 local/bench.py and docs/performance/.
Uses dedicated schemas benchc_<run_id>_10000 and benchc_<run_id>_100000.
"""
import argparse
import concurrent.futures as futures
import csv
import hashlib
import json
import math
import os
from pathlib import Path
import re
import secrets
import shutil
import statistics
import subprocess
import sys
import tempfile
import threading
import time
import zipfile
import requests

import run as local_env
from run import DATA, ROOT, database, ensure_task_indexes, listening, mappers, sql

DIR = DATA / 'bench_c'
OUT_DIR = ROOT / 'docs' / 'approval' / 'round2' / 'c'
DEFAULT_BASELINE_REF = '9b2c0b1df878dd64a50fb71dbb60c4f5716c74fa'
BASE = 'http://127.0.0.1:18084/it/'
LIST = 'bdap/bdapApp/list'
SIZES = [10000, 100000]
GROUPS = {
    'C0': {'candidate_idx': False, 'deferred': False, 'desc': 'Baseline B2 (existing indexes, PageHelper SQL)'},
    'C1': {'candidate_idx': True,  'deferred': False, 'desc': 'Candidate indexes only (status + owner_id), SQL unchanged'},
    'C2': {'candidate_idx': False, 'deferred': True,  'desc': 'Existing indexes only, Deferred Join on default sort'},
    'C3': {'candidate_idx': True,  'deferred': True,  'desc': 'Candidate indexes + Deferred Join combined'},
}
ROUND_ORDERS = [
    ['C0', 'C1', 'C2', 'C3'],
    ['C3', 'C2', 'C1', 'C0'],
    ['C1', 'C3', 'C0', 'C2'],
]
CLIENTS = 16
DURATION = 30
PAGES = (1, 2, 10, 50)
BENCH_MODE = 'real'  # 'real' (C0/C1 use baseline-ref WAR+mappers, C2/C3 use candidate) or 'simulated'


def sha256_file(path):
    h = hashlib.sha256()
    with Path(path).open('rb') as f:
        for chunk in iter(lambda: f.read(65536), b''):
            h.update(chunk)
    return h.hexdigest()


def git_rev(ref):
    return subprocess.check_output(['git', 'rev-parse', ref], cwd=ROOT, text=True).strip()


def save_json(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')


def percentile(values, p):
    s = sorted(values)
    idx = max(0, math.ceil(p * len(s)) - 1)
    return round(s[idx], 2)


def build_variant(label, source_dir, git_sha, source_label):
    out_dir = DIR / label
    out_dir.mkdir(parents=True, exist_ok=True)
    subprocess.run([shutil.which('mvn.cmd'), '-B', '-ntp', '-Plocal', 'clean', 'package', '-DskipTests'],
                   cwd=source_dir, check=True)
    mapper_dir = out_dir / 'mapper'
    if mapper_dir.exists():
        shutil.rmtree(mapper_dir)
    mappers(mapper_dir, source_dir)
    war_src = max((Path(source_dir) / 'bocit-admin/target').glob('bocit-admin-local-*.war'), key=lambda p: p.stat().st_mtime)
    war_dst = out_dir / 'app.war'
    shutil.copyfile(war_src, war_dst)
    info = {
        'label': label,
        'git_sha': git_sha,
        'source': source_label,
        'war_path': str(war_dst.relative_to(ROOT)) if war_dst.is_relative_to(ROOT) else str(war_dst),
        'war_sha256': sha256_file(war_dst),
        'mapper_dir': str(mapper_dir.relative_to(ROOT)) if mapper_dir.is_relative_to(ROOT) else str(mapper_dir),
    }
    print(f"Built {label} WAR ({git_sha[:12]}): {war_dst} sha256={info['war_sha256'][:16]}", flush=True)
    return info


def build_war(baseline_ref=DEFAULT_BASELINE_REF, mode='real'):
    if listening(8082) or listening(18084):
        raise RuntimeError('Stop local app (8082) and benchmark (18084) before building')
    DIR.mkdir(parents=True, exist_ok=True)
    manifest = {
        'mode': mode,
        'baseline_ref': baseline_ref,
        'built_at': time.strftime('%Y-%m-%dT%H:%M:%S%z'),
        'variants': {},
    }
    head_sha = git_rev('HEAD')
    manifest['variants']['candidate'] = build_variant('candidate', ROOT, head_sha, 'working-tree')
    if mode == 'real':
        base_sha = git_rev(baseline_ref)
        with tempfile.TemporaryDirectory(dir=DIR, prefix='src-base-') as tmp:
            archive = Path(tmp) / 'baseline.zip'
            subprocess.run(['git', 'archive', '--format=zip', '-o', str(archive), base_sha], cwd=ROOT, check=True)
            src_dir = Path(tmp) / 'src'
            src_dir.mkdir()
            with zipfile.ZipFile(archive) as z:
                z.extractall(src_dir)
            manifest['variants']['baseline'] = build_variant('baseline', src_dir, base_sha, f'git-archive:{base_sha}')
    save_json(DIR / 'build-manifest.json', manifest)
    return manifest


def load_manifest():
    p = DIR / 'build-manifest.json'
    if not p.exists():
        raise RuntimeError('Missing .local/bench_c/build-manifest.json. Run bench_c.py build first.')
    return json.loads(p.read_text(encoding='utf-8'))


def group_variant(group_name, manifest=None):
    m = manifest or load_manifest()
    if BENCH_MODE == 'real' and group_name in ('C0', 'C1'):
        if 'baseline' not in m['variants']:
            raise RuntimeError('Real-baseline mode requires baseline build. Re-run: bench_c.py build --mode real --baseline-ref <sha>')
        return m['variants']['baseline']
    return m['variants']['candidate']


def provenance_summary():
    m = load_manifest()
    groups = {}
    for g in ('C0', 'C1', 'C2', 'C3'):
        v = group_variant(g, m)
        groups[g] = {
            'variant': v['label'],
            'git_sha': v['git_sha'],
            'source': v['source'],
            'war_sha256': v['war_sha256'],
            'mapper_dir': v['mapper_dir'],
        }
    return {
        'comparison_mode': BENCH_MODE,
        'baseline_ref': m.get('baseline_ref'),
        'built_at': m.get('built_at'),
        'groups': groups,
    }


def install_all_indexes(db):
    ensure_task_indexes(db)
    candidates = [
        ('bdap_app', 'ix_app_pending_c',
         'CREATE INDEX ix_app_pending_c ON bdap_app (assign_group, status, owner, assignee, submitted_time, id, app_created_by)'),
        ('bdap_app', 'ix_app_processing_c',
         'CREATE INDEX ix_app_processing_c ON bdap_app (owner_id, status, assign_group, submitted_time, id, assignee)'),
    ]
    for table, name, ddl in candidates:
        if not sql(f"SHOW INDEX FROM {table} WHERE Key_name='{name}'", db):
            sql(ddl, db)


def apply_group_indexes(db, candidate_idx):
    assert re.fullmatch(r'benchc_[0-9a-f]{10}_(10000|100000)', db), db
    install_all_indexes(db)
    # Existing ix_comment_review stays VISIBLE in all groups.
    sql("ALTER TABLE bdap_comment ALTER INDEX ix_comment_review VISIBLE", db)
    if candidate_idx:
        sql("ALTER TABLE bdap_app ALTER INDEX ix_app_pending INVISIBLE", db)
        sql("ALTER TABLE bdap_app ALTER INDEX ix_app_pending_c VISIBLE", db)
        sql("ALTER TABLE bdap_app ALTER INDEX ix_app_processing_c VISIBLE", db)
    else:
        sql("ALTER TABLE bdap_app ALTER INDEX ix_app_pending VISIBLE", db)
        sql("ALTER TABLE bdap_app ALTER INDEX ix_app_pending_c INVISIBLE", db)
        sql("ALTER TABLE bdap_app ALTER INDEX ix_app_processing_c INVISIBLE", db)
    sql("ANALYZE TABLE bdap_app, bdap_comment", db)


def seed():
    DIR.mkdir(parents=True, exist_ok=True)
    if (DIR / 'schemas.json').exists():
        print('Using existing Batch C schemas:', (DIR / 'schemas.json').read_text(encoding='utf-8').strip())
        database(benchmark=True)
        return
    database(benchmark=True)
    if int(sql('SELECT @@performance_schema_max_sql_text_length')) < 4096:
        raise RuntimeError('Restart MySQL with benchmark=True so performance_schema_max_sql_text_length >= 4096')
    run_id = secrets.token_hex(5)
    user = 'benchc_' + run_id
    password = secrets.token_hex(24)
    (DIR / 'db.key').write_text(password, encoding='utf-8')
    sql(f"CREATE USER '{user}'@'localhost' IDENTIFIED BY '{password}'")
    for n in SIZES:
        db = f'{user}_{n}'
        sql(f'CREATE DATABASE {db} CHARACTER SET utf8mb4')
        for path in ['sql/ry_20190401.sql', 'sql/quartz.sql', 'local/demo.sql', 'local/activiti.sql']:
            sql(Path(path).read_text(encoding='utf-8-sig'), db)
        local_env.ensure_approval_columns(db)
        for path in ['local/approval.sql', 'local/recovery.sql', 'local/notifications.sql']:
            sql(Path(path).read_text(encoding='utf-8-sig'), db)
        sql(f'SET @size={n};\n' + Path('local/bench_c_data.sql').read_text(encoding='utf-8-sig'), db)
        install_all_indexes(db)
        sql(f"GRANT SELECT,INSERT,UPDATE,DELETE,EXECUTE ON {db}.* TO '{user}'@'localhost'")
        counts = sql("SELECT (SELECT COUNT(*) FROM bdap_app), (SELECT COUNT(*) FROM bdap_comment)", db)
        print(f'Seeded {db}: apps/comments = {counts}', flush=True)
    save_json(DIR / 'schemas.json', {'user': user})


def load_schema_info():
    info = json.loads((DIR / 'schemas.json').read_text(encoding='utf-8'))
    user = info['user']
    assert re.fullmatch(r'benchc_[0-9a-f]{10}', user), user
    return user


def start_server(group_name, db, user):
    if listening(18084):
        raise RuntimeError('Port 18084 already occupied')
    cfg = GROUPS[group_name]
    variant = group_variant(group_name)
    war_path = (ROOT / variant['war_path']) if not Path(variant['war_path']).is_absolute() else Path(variant['war_path'])
    mapper_path = (ROOT / variant['mapper_dir']) if not Path(variant['mapper_dir']).is_absolute() else Path(variant['mapper_dir'])
    print(f"Starting {group_name} [{BENCH_MODE}]: variant={variant['label']} sha={variant['git_sha'][:12]} war_sha256={variant['war_sha256'][:12]}", flush=True)
    apply_group_indexes(db, cfg['candidate_idx'])
    url = (
        f'jdbc:mysql://127.0.0.1:{local_env.DBPORT}/{db}'
        '?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai&characterEncoding=UTF-8'
    )
    cmd = [
        'java', '-Xmx512m', '-Dfile.encoding=UTF-8', '-Dspring.profiles.active=local',
        '-jar', str(war_path),
        '--server.port=18084',
        '--server.address=127.0.0.1',
        '--bocit.recovery.enabled=false',
        f"--bocit.query.deferred-join={'true' if cfg['deferred'] else 'false'}",
        '--spring.datasource.druid.master.url=' + url,
        '--spring.datasource.druid.master.username=' + user,
        '--mybatis.mapperLocations=file:' + mapper_path.as_posix() + '/**/*Mapper.xml',
    ]
    with (DIR / f'{group_name}.log').open('wb') as log:
        p = subprocess.Popen(
            cmd,
            env=dict(os.environ,
                     BOCIT_LOCAL_DB_PASSWORD=(DIR / 'db.key').read_text(encoding='utf-8').strip(),
                     BOCIT_WORKFLOW_TOKEN=secrets.token_hex(24)),
            stdout=log, stderr=subprocess.STDOUT,
            creationflags=subprocess.CREATE_NO_WINDOW,
        )
    for _ in range(90):
        if p.poll() is not None:
            break
        if listening(18084):
            return p
        time.sleep(1)
    p.terminate()
    raise RuntimeError(f'Benchmark app failed to start for {group_name}; see .local/bench_c/{group_name}.log')


def stop_server(p):
    p.terminate()
    try:
        p.wait(timeout=20)
    except subprocess.TimeoutExpired:
        p.kill()
        p.wait(timeout=10)


def login(username='reviewer', warmup_nav=True):
    s = requests.Session()
    s.trust_env = False
    r = s.post(BASE + 'login', data=dict(username=username, password='BocitDemo8!', rememberMe='false'), timeout=20)
    assert r.json()['code'] == 0, (username, r.text[:200])
    if warmup_nav:
        s.get(BASE + 'index', timeout=20).raise_for_status()
        s.get(BASE + 'bdap/bdapApp/pending', timeout=20).raise_for_status()
    return s


def fetch_page(s, kind, size, num=1, order_col='submittedTime', direction='desc'):
    r = s.post(
        BASE + LIST + kind,
        data=dict(pageNum=num, pageSize=size, orderByColumn=order_col, isAsc=direction),
        timeout=30,
    )
    r.raise_for_status()
    data = r.json()
    if data.get('code') != 0 or not isinstance(data.get('rows'), list):
        raise ValueError(r.text[:200])
    return data


def oracle_rows(db, kind, dept, roles, viewer_id, order_col='submittedTime', direction='desc'):
    """Independent ground-truth SQL oracle returning exact expected tuples."""
    role_list = ",".join(f"'{r}'" for r in roles)
    d = 'ASC' if direction == 'asc' else 'DESC'
    col_map = {
        'submittedTime': 'a.submitted_time',
        'refNo': 'a.ref_no',
        'params.bizName': 'b.biz_name',
    }
    order_expr = f"{col_map[order_col]} {d}, a.id {d}"
    if kind == 'Pending':
        q = (
            f"SELECT a.id, IFNULL(a.app_created_by,0), IFNULL(u.user_name,'') "
            f"FROM bdap_app a LEFT JOIN bdap_business b ON a.biz_id=b.id "
            f"LEFT JOIN sys_user u ON u.user_id=a.app_created_by "
            f"WHERE a.assign_group='{dept}' AND a.owner IS NULL AND a.status='p' "
            f"AND a.app_created_by <> {viewer_id} AND a.assignee IN ({role_list}) "
            f"ORDER BY {order_expr}"
        )
    elif kind == 'Processing':
        q = (
            f"SELECT a.id, IFNULL(a.owner_id,0), IFNULL(a.owner,'') "
            f"FROM bdap_app a LEFT JOIN bdap_business b ON a.biz_id=b.id "
            f"WHERE a.assign_group='{dept}' AND a.owner_id={viewer_id} AND a.status='p' "
            f"AND a.assignee IN ({role_list}) "
            f"ORDER BY {order_expr}"
        )
    else:
        q = (
            f"SELECT a.id, m.id, IFNULL(r.user_name,''), IFNULL(m.action_type,''), "
            f"DATE_FORMAT(m.created_time,'%Y-%m-%d %H:%i:%s') "
            f"FROM bdap_comment m INNER JOIN bdap_app a ON a.id=m.app_id "
            f"LEFT JOIN bdap_business b ON a.biz_id=b.id "
            f"LEFT JOIN sys_user r ON r.user_id=m.created_by "
            f"WHERE m.assign_group='{dept}' AND m.action_event='check' AND m.assignee IN ({role_list}) "
            f"ORDER BY {order_expr}, m.id {d}"
        )
    out = sql(q, db)
    rows = []
    for line in out.splitlines():
        if not line:
            continue
        p = line.split('\t')
        if kind == 'Processed':
            rows.append((int(p[0]), int(p[1]), p[2], p[3], p[4]))
        else:
            rows.append((int(p[0]), int(p[1]), p[2]))
    return rows


def extract_processed_tuple(row, require_comment_id):
    params = row.get('params') or {}
    if require_comment_id:
        assert 'commentId' in params and params['commentId'] is not None, f'Candidate build must return params.commentId: {row}'
        return (row['id'], int(params['commentId']), params.get('checker', ''))
    if 'commentId' in params and params['commentId'] is not None:
        return (row['id'], int(params['commentId']), params.get('checker', ''))
    return (row['id'], params.get('checker', ''), str(params.get('actionType', '')), str(params.get('createdTime', ''))[:19])


def project_oracle(kind, expected, use_comment_id):
    if kind != 'Processed':
        return expected
    if use_comment_id:
        return [(r[0], r[1], r[2]) for r in expected]
    return [(r[0], r[2], r[3], r[4]) for r in expected]


def verify_equivalence(user):
    """Full 10k equivalence across C0, C1, C2, C3 against independent oracle: differences MUST be 0."""
    db = f'{user}_10000'
    oracles = {
        ('reviewer', 'Pending'): oracle_rows(db, 'Pending', 'ITD', ['checker'], 2),
        ('reviewer', 'Processing'): oracle_rows(db, 'Processing', 'ITD', ['checker'], 2),
        ('reviewer', 'Processed'): oracle_rows(db, 'Processed', 'ITD', ['checker'], 2),
        ('dispatcher', 'Pending'): oracle_rows(db, 'Pending', 'ITD', ['checker', 'developer'], 46),
        ('dispatcher', 'Processing'): oracle_rows(db, 'Processing', 'ITD', ['checker', 'developer'], 46),
        ('dispatcher', 'Processed'): oracle_rows(db, 'Processed', 'ITD', ['checker', 'developer'], 46),
        ('outside', 'Pending'): oracle_rows(db, 'Pending', 'OTHER', ['checker'], 44),
        ('outside', 'Processing'): oracle_rows(db, 'Processing', 'OTHER', ['checker'], 44),
        ('outside', 'Processed'): oracle_rows(db, 'Processed', 'OTHER', ['checker'], 44),
        ('emptyuser', 'Pending'): [],
        ('emptyuser', 'Processing'): [],
        ('emptyuser', 'Processed'): [],
    }
    sort_oracles = {}
    for kind in ('Pending', 'Processing', 'Processed'):
        for col in ('submittedTime', 'refNo', 'params.bizName'):
            for direction in ('asc', 'desc'):
                sort_oracles[(kind, col, direction)] = oracle_rows(db, kind, 'ITD', ['checker'], 2, col, direction)

    report = {'provenance': provenance_summary(), 'groups': {}}
    for group in ('C0', 'C1', 'C2', 'C3'):
        variant = group_variant(group)
        is_candidate = variant['label'] == 'candidate'
        proc = start_server(group, db, user)
        checks = 0
        used_comment_id = is_candidate
        try:
            # 1. reviewer full pagination at pageSize = 20, 37, 50 across Pending, Processing, Processed
            with login('reviewer', warmup_nav=False) as s:
                for kind in ('Pending', 'Processing', 'Processed'):
                    expected_raw = oracles[('reviewer', kind)]
                    for size in (20, 37, 50):
                        pages = max(1, (len(expected_raw) + size - 1) // size)
                        collected = []
                        detected_cid = None
                        for num in range(1, pages + 1):
                            data = fetch_page(s, kind, size, num)
                            assert data['total'] == len(expected_raw), (group, kind, size, num, data['total'], len(expected_raw))
                            for r in data['rows']:
                                if kind == 'Pending':
                                    assert r['appCreatedBy'] != 2
                                    collected.append((r['id'], r['appCreatedBy'], r['params']['applicant']))
                                elif kind == 'Processing':
                                    assert r['ownerId'] == 2
                                    collected.append((r['id'], r['ownerId'], r['owner']))
                                else:
                                    if detected_cid is None:
                                        detected_cid = is_candidate or ('commentId' in (r.get('params') or {}))
                                        used_comment_id = detected_cid
                                    collected.append(extract_processed_tuple(r, is_candidate))
                            checks += 1
                        expected = project_oracle(kind, expected_raw, detected_cid if detected_cid is not None else is_candidate)
                        assert collected == expected, (group, kind, size, len(collected), len(expected))
                        if kind == 'Processed':
                            # Confirm repeated approvals per app_id are preserved (not deduplicated by app_id).
                            distinct_apps = len({t[0] for t in collected})
                            assert len(collected) == 2 * distinct_apps == 2000, (group, len(collected), distinct_apps)

                    # Check asc/desc for submittedTime, refNo, params.bizName (first page!)
                    for col in ('submittedTime', 'refNo', 'params.bizName'):
                        for direction in ('asc', 'desc'):
                            exp_raw = sort_oracles[(kind, col, direction)]
                            first = fetch_page(s, kind, 50, 1, col, direction)
                            assert first['total'] == len(exp_raw)
                            if kind == 'Processed':
                                has_cid = is_candidate or bool(first['rows'] and 'commentId' in (first['rows'][0].get('params') or {}))
                                got_first = [extract_processed_tuple(r, is_candidate) for r in first['rows']]
                                exp = project_oracle(kind, exp_raw, has_cid)
                            elif kind == 'Processing':
                                got_first = [(r['id'], r['ownerId'], r['owner']) for r in first['rows']]
                                exp = exp_raw
                            else:
                                got_first = [(r['id'], r['appCreatedBy'], r['params']['applicant']) for r in first['rows']]
                                exp = exp_raw
                            assert got_first == exp[:50], (group, kind, col, direction)
                            checks += 1

            # 2. Multi-role (dispatcher), cross-dept (outside), empty-result (emptyuser) full pagination at size=50
            for uname, uid in (('dispatcher', 46), ('outside', 44), ('emptyuser', 47)):
                with login(uname, warmup_nav=False) as s:
                    for kind in ('Pending', 'Processing', 'Processed'):
                        expected_raw = oracles[(uname, kind)]
                        pages = max(1, (len(expected_raw) + 49) // 50)
                        collected = []
                        detected_cid = None
                        for num in range(1, pages + 1):
                            data = fetch_page(s, kind, 50, num)
                            assert data['total'] == len(expected_raw), (group, uname, kind, data['total'], len(expected_raw))
                            for r in data['rows']:
                                if kind == 'Pending':
                                    assert r['appCreatedBy'] != uid
                                    collected.append((r['id'], r['appCreatedBy'], r['params']['applicant']))
                                elif kind == 'Processing':
                                    assert r['ownerId'] == uid
                                    collected.append((r['id'], r['ownerId'], r['owner']))
                                else:
                                    if detected_cid is None:
                                        detected_cid = is_candidate or ('commentId' in (r.get('params') or {}))
                                    collected.append(extract_processed_tuple(r, is_candidate))
                            checks += 1
                        expected = project_oracle(kind, expected_raw, detected_cid if detected_cid is not None else is_candidate)
                        assert collected == expected, (group, uname, kind, len(collected), len(expected))
        finally:
            stop_server(proc)
        report['groups'][group] = {
            'status': 'PASS',
            'differences': 0,
            'page_checks': checks,
            'variant': variant['label'],
            'git_sha': variant['git_sha'],
            'processed_match_mode': 'exact_commentId' if used_comment_id else 'comparable_fields_without_commentId',
            'totals': {f'{u}_{k}': len(v) for (u, k), v in oracles.items()},
        }
        print(
            f"PASS equivalence {group} ({variant['label']} {variant['git_sha'][:8]}, "
            f"processed={report['groups'][group]['processed_match_mode']}): 0 differences across {checks} page checks",
            flush=True,
        )
    save_json(OUT_DIR / 'equivalence-10k.json', report)
    return report


def digests(db):
    result = sql(
        f"SELECT DIGEST, COUNT_STAR, SUM_ROWS_EXAMINED, HEX(QUERY_SAMPLE_TEXT) "
        f"FROM performance_schema.events_statements_summary_by_digest "
        f"WHERE SCHEMA_NAME='{db}' AND DIGEST_TEXT LIKE 'SELECT%'"
    )
    out = {}
    for line in filter(None, result.splitlines()):
        key, count, rows, sample = line.split('\t')
        stmt = ' '.join(bytes.fromhex(sample).decode('utf-8', 'replace').split())
        if 'bdap_app' in stmt.lower() or 'bdap_comment' in stmt.lower():
            out[key] = (int(count), int(rows), stmt)
    return out


def probe_sql(user):
    """Capture separate detail & count SQL calls, examined rows, and EXPLAIN plans at 100k for pageSize 20 & 50."""
    db = f'{user}_100000'
    all_probes = {}
    for group in ('C0', 'C1', 'C2', 'C3'):
        proc = start_server(group, db, user)
        group_probes = []
        try:
            for uname in ('reviewer', 'dispatcher'):
                with login(uname) as s:
                    for kind in ('Pending', 'Processing', 'Processed'):
                        fetch_page(s, kind, 20, 1)  # warm up Shiro roles
                        for size in (20, 50):
                            sql('TRUNCATE TABLE performance_schema.events_statements_summary_by_digest')
                            before = digests(db)
                            resp = fetch_page(s, kind, size, 1)
                            after = digests(db)
                            queries = []
                            for k, (cnt, ex, text) in after.items():
                                c0, e0, *_ = before.get(k, (0, 0))
                                if cnt > c0:
                                    qkind = 'count' if 'count(' in text.lower() else 'detail'
                                    plan = sql('EXPLAIN ' + text, db).splitlines()
                                    queries.append({
                                        'role': qkind,
                                        'calls': cnt - c0,
                                        'examined': ex - e0,
                                        'sql': text,
                                        'plan': plan,
                                    })
                            queries.sort(key=lambda x: x['role'])
                            entry = {
                                'group': group,
                                'user': uname,
                                'kind': kind,
                                'pageSize': size,
                                'total': resp['total'],
                                'returned': len(resp['rows']),
                                'total_calls': sum(q['calls'] for q in queries),
                                'total_examined': sum(q['examined'] for q in queries),
                                'queries': queries,
                            }
                            group_probes.append(entry)
                            if uname == 'reviewer' and size == 50:
                                print(
                                    f"Probe {group} {uname} {kind} p50: calls={entry['total_calls']}, "
                                    f"examined={entry['total_examined']}, "
                                    + ", ".join(f"{q['role']}={q['examined']}" for q in queries),
                                    flush=True,
                                )
        finally:
            stop_server(proc)
        all_probes[group] = group_probes
    save_json(OUT_DIR / 'sql-probes-100k.json', {'provenance': provenance_summary(), 'groups': all_probes})
    return all_probes


def run_sustained_once(group, round_no, db, user):
    proc = start_server(group, db, user)
    try:
        clients = [login('reviewer') for _ in range(CLIENTS)]
        ready = threading.Barrier(CLIENTS + 1, timeout=120)
        start_ev = threading.Event()
        samples = []
        expected_totals = {'Pending': 8000, 'Processing': 5000, 'Processed': 20000}
        kinds = ('Pending', 'Processing', 'Processed')
        deadline_holder = [0.0]

        def work(i):
            s = clients[i]
            # 8 warmup calls per session across all 3 endpoints & 4 pages (1, 2, 10, 50).
            seq = [(kinds[(j + i) % 3], PAGES[(j // 3 + i) % len(PAGES)]) for j in range(12)]
            for kind, num in seq[:8]:
                fetch_page(s, kind, 50, num)
            ready.wait()
            if not start_ev.wait(timeout=90):
                raise RuntimeError('Sync timeout')
            idx = 0
            while time.perf_counter() < deadline_holder[0]:
                kind, num = seq[idx % 12]
                idx += 1
                t0 = time.perf_counter()
                try:
                    data = fetch_page(s, kind, 50, num)
                    ms = round((time.perf_counter() - t0) * 1000, 3)
                    cnt = len(data['rows'])
                    valid = int(cnt == 50 and data['total'] == expected_totals[kind])
                    samples.append((round_no, group, kind, num, ms, cnt, valid, ''))
                except Exception as exc:
                    ms = round((time.perf_counter() - t0) * 1000, 3)
                    samples.append((round_no, group, kind, num, ms, 0, 0, type(exc).__name__))

        with futures.ThreadPoolExecutor(max_workers=CLIENTS) as pool:
            jobs = [pool.submit(work, i) for i in range(CLIENTS)]
            ready.wait()
            t0 = time.perf_counter()
            deadline_holder[0] = t0 + DURATION
            start_ev.set()
            for j in jobs:
                j.result()
            elapsed = time.perf_counter() - t0
        for s in clients:
            s.close()

        summary = []
        for k in ('Pending', 'Processing', 'Processed', 'Mixed'):
            sub = [r for r in samples if k == 'Mixed' or r[2] == k]
            lat = [r[4] for r in sub]
            stats = {
                'round': round_no,
                'group': group,
                'kind': k,
                'pageSize': 50,
                'clients': CLIENTS,
                'requests': len(sub),
                'errors': sum(bool(r[7]) for r in sub),
                'valid': sum(r[6] for r in sub),
                'page_errors': len(sub) - sum(r[6] for r in sub),
                'mean_ms': round(statistics.mean(lat), 2),
                'p50_ms': round(statistics.median(lat), 2),
                'p95_ms': percentile(lat, 0.95),
                'p99_ms': percentile(lat, 0.99),
                'rps': round(len(sub) / elapsed, 2),
                'seconds': round(elapsed, 4),
            }
            summary.append(stats)
        print(
            f"Round {round_no} {group}: " + ", ".join(
                f"{st['kind']} P95={st['p95_ms']}ms(RPS={st['rps']},err={st['errors']},pgErr={st['page_errors']})"
                for st in summary
            ),
            flush=True,
        )
        return summary, samples
    finally:
        stop_server(proc)


def run_perf(user):
    db = f'{user}_100000'
    all_summaries = []
    all_samples = []
    for r_idx, order in enumerate(ROUND_ORDERS, start=1):
        for group in order:
            summ, samps = run_sustained_once(group, r_idx, db, user)
            all_summaries.extend(summ)
            all_samples.extend(samps)

    OUT_DIR.mkdir(parents=True, exist_ok=True)
    with (OUT_DIR / 'perf-samples-100k.csv').open('w', encoding='utf-8', newline='') as f:
        w = csv.writer(f)
        w.writerow(['round', 'group', 'kind', 'page', 'ms', 'rows', 'valid', 'error'])
        w.writerows(all_samples)

    with (OUT_DIR / 'perf-summary-100k.csv').open('w', encoding='utf-8', newline='') as f:
        fields = ['round', 'group', 'kind', 'pageSize', 'clients', 'requests', 'errors', 'valid',
                  'page_errors', 'mean_ms', 'p50_ms', 'p95_ms', 'p99_ms', 'rps', 'seconds']
        w = csv.DictWriter(f, fieldnames=fields)
        w.writeheader()
        w.writerows(all_summaries)

    # Aggregate median P95 and median RPS across 3 rounds per (group, kind)
    agg = {}
    for group in ('C0', 'C1', 'C2', 'C3'):
        agg[group] = {}
        for kind in ('Pending', 'Processing', 'Processed', 'Mixed'):
            rows = [r for r in all_summaries if r['group'] == group and r['kind'] == kind]
            agg[group][kind] = {
                'p50_median_ms': round(statistics.median(r['p50_ms'] for r in rows), 2),
                'p95_median_ms': round(statistics.median(r['p95_ms'] for r in rows), 2),
                'p99_median_ms': round(statistics.median(r['p99_ms'] for r in rows), 2),
                'rps_median': round(statistics.median(r['rps'] for r in rows), 2),
                'total_requests': sum(r['requests'] for r in rows),
                'total_errors': sum(r['errors'] for r in rows),
                'total_page_errors': sum(r['page_errors'] for r in rows),
                'round_p95s': [r['p95_ms'] for r in rows],
            }
    save_json(OUT_DIR / 'perf-aggregate-100k.json', {
        'provenance': provenance_summary(),
        'orders': ROUND_ORDERS,
        'aggregate': agg,
        'rounds': all_summaries,
    })
    return agg


WRITE_BENCH_JAVA = r"""
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;

public class WriteBench {
    public static void main(String[] args) throws Exception {
        String url = args[0];
        String user = args[1];
        String pass = args[2];
        int workers = Integer.parseInt(args[3]);
        int pairsPerWorker = Integer.parseInt(args[4]); // each pair = 1 claim + 1 release
        // Use unclaimed pending ITD checker rows (id = 10, 20, 30, ... excluding % 50 == 0).
        List<Integer> ids = new ArrayList<>();
        for (int n = 10; ids.size() < workers * pairsPerWorker; n += 10) {
            if (n % 50 != 0) ids.add(n);
        }

        List<Double> latencies = Collections.synchronizedList(new ArrayList<>());
        ExecutorService pool = Executors.newFixedThreadPool(workers);
        CountDownLatch ready = new CountDownLatch(workers);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<?>> futs = new ArrayList<>();

        for (int w = 0; w < workers; w++) {
            final int start = w * pairsPerWorker;
            futs.add(pool.submit(() -> {
                try (Connection c = DriverManager.getConnection(url, user, pass)) {
                    c.setAutoCommit(false);
                    PreparedStatement reserveClaim = c.prepareStatement(
                        "update bdap_app set version=version+1 where id=? and version=? and status='p' and owner_id is null and owner is null");
                    PreparedStatement saveClaim = c.prepareStatement(
                        "update bdap_app set owner_id=2, owner='Local Reviewer', app_updated_by=2, app_updated_time=now() where id=? and version=?");
                    PreparedStatement reserveRel = c.prepareStatement(
                        "update bdap_app set version=version+1 where id=? and version=? and status='p' and owner_id=2");
                    PreparedStatement saveRel = c.prepareStatement(
                        "update bdap_app set owner_id=null, owner=null, app_updated_by=2, app_updated_time=now() where id=? and version=?");
                    PreparedStatement readVer = c.prepareStatement("select version from bdap_app where id=?");

                    ready.countDown();
                    go.await();
                    for (int k = 0; k < pairsPerWorker; k++) {
                        int id = ids.get(start + k);
                        readVer.setInt(1, id);
                        int ver;
                        try (ResultSet rs = readVer.executeQuery()) { rs.next(); ver = rs.getInt(1); }

                        long t0 = System.nanoTime();
                        reserveClaim.setInt(1, id); reserveClaim.setInt(2, ver);
                        if (reserveClaim.executeUpdate() != 1) throw new IllegalStateException("claim reserve failed " + id);
                        saveClaim.setInt(1, id); saveClaim.setInt(2, ver + 1);
                        if (saveClaim.executeUpdate() != 1) throw new IllegalStateException("claim save failed " + id);
                        c.commit();
                        latencies.add((System.nanoTime() - t0) / 1_000_000.0);

                        long t1 = System.nanoTime();
                        reserveRel.setInt(1, id); reserveRel.setInt(2, ver + 1);
                        if (reserveRel.executeUpdate() != 1) throw new IllegalStateException("rel reserve failed " + id);
                        saveRel.setInt(1, id); saveRel.setInt(2, ver + 2);
                        if (saveRel.executeUpdate() != 1) throw new IllegalStateException("rel save failed " + id);
                        c.commit();
                        latencies.add((System.nanoTime() - t1) / 1_000_000.0);
                    }
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }));
        }
        ready.await();
        long wall0 = System.nanoTime();
        go.countDown();
        for (Future<?> f : futs) f.get();
        double wallSec = (System.nanoTime() - wall0) / 1_000_000_000.0;
        pool.shutdown();

        Collections.sort(latencies);
        int n = latencies.size();
        double sum = 0; for (double v : latencies) sum += v;
        double p50 = latencies.get(n / 2);
        double p95 = latencies.get((int) Math.ceil(0.95 * n) - 1);
        double p99 = latencies.get((int) Math.ceil(0.99 * n) - 1);
        System.out.printf(Locale.US,
            "{\"ops\":%d,\"wall_sec\":%.4f,\"mean_ms\":%.3f,\"p50_ms\":%.3f,\"p95_ms\":%.3f,\"p99_ms\":%.3f,\"ops_per_sec\":%.2f}%n",
            n, wallSec, sum / n, p50, p95, p99, n / wallSec);
    }
}
"""


def run_write_regression(user):
    """Measure claim+release write P50/P95, InnoDB row lock waits, and index sizes on 100k table."""
    db = f'{user}_100000'
    wb_dir = DIR / 'write_bench'
    wb_dir.mkdir(parents=True, exist_ok=True)
    src = wb_dir / 'WriteBench.java'
    src.write_text(WRITE_BENCH_JAVA, encoding='utf-8')
    driver = next((ROOT / 'boc-core-workflow/target/lib').glob('mysql-connector-j-*.jar'))
    subprocess.run(['javac', '-encoding', 'UTF-8', str(src)], check=True)

    url = (
        f'jdbc:mysql://127.0.0.1:{local_env.DBPORT}/{db}'
        '?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai&characterEncoding=UTF-8'
    )
    password = (DIR / 'db.key').read_text(encoding='utf-8').strip()

    def lock_stats():
        rows = sql("SHOW GLOBAL STATUS WHERE Variable_name IN ('Innodb_row_lock_waits','Innodb_row_lock_time')").splitlines()
        return {r.split('\t')[0]: int(r.split('\t')[1]) for r in rows if '\t' in r}

    def index_sizes():
        rows = sql(
            f"SELECT TABLE_NAME, DATA_LENGTH, INDEX_LENGTH "
            f"FROM information_schema.TABLES WHERE TABLE_SCHEMA='{db}' AND TABLE_NAME IN ('bdap_app','bdap_comment')"
        ).splitlines()
        out = {}
        for r in rows:
            t, d, i = r.split('\t')
            out[t] = {'data_bytes': int(d), 'index_bytes': int(i), 'index_mb': round(int(i) / (1024 * 1024), 2)}
        return out

    # Note: In MySQL 8, INVISIBLE indexes are still maintained on writes!
    # Therefore to measure TRUE write impact of candidate indexes vs baseline indexes,
    # we swap cleanly between existing-only and candidate-only index sets in alternating rounds
    # (with a short warmup after each DDL swap) to eliminate cold-buffer or ordering bias.
    def set_write_indexes(mode):
        if mode == 'existing':
            for idx in ('ix_app_pending_c', 'ix_app_processing_c'):
                if sql(f"SHOW INDEX FROM bdap_app WHERE Key_name='{idx}'", db):
                    sql(f"DROP INDEX {idx} ON bdap_app", db)
            ensure_task_indexes(db)
            sql("ALTER TABLE bdap_app ALTER INDEX ix_app_pending VISIBLE", db)
        else:
            if sql("SHOW INDEX FROM bdap_app WHERE Key_name='ix_app_pending'", db):
                sql("DROP INDEX ix_app_pending ON bdap_app", db)
            for idx, ddl in [
                ('ix_app_pending_c', 'CREATE INDEX ix_app_pending_c ON bdap_app (assign_group, status, owner, assignee, submitted_time, id, app_created_by)'),
                ('ix_app_processing_c', 'CREATE INDEX ix_app_processing_c ON bdap_app (owner_id, status, assign_group, submitted_time, id, assignee)'),
            ]:
                if not sql(f"SHOW INDEX FROM bdap_app WHERE Key_name='{idx}'", db):
                    sql(ddl, db)
        sql("ANALYZE TABLE bdap_app, bdap_comment", db)

    cp = f"{wb_dir}{os.pathsep}{driver}"
    by_mode = {'existing': [], 'candidate': []}
    sizes_by_mode = {}
    # Alternating sequence: E, C, C, E, E, C -> 3 rounds per mode (each round runs warmup + 1,200 txns).
    schedule = [('existing', 1), ('candidate', 1), ('candidate', 2), ('existing', 2), ('existing', 3), ('candidate', 3)]
    current_mode = None
    for mode, r in schedule:
        if mode != current_mode:
            set_write_indexes(mode)
            current_mode = mode
            sizes_by_mode[mode] = index_sizes()
            # Warm up InnoDB pages & JDBC path after DDL rebuild.
            subprocess.run(['java', '-cp', cp, 'WriteBench', url, user, password, '4', '30'],
                           capture_output=True, text=True, check=True)
        before_lock = lock_stats()
        p = subprocess.run(
            ['java', '-cp', cp, 'WriteBench', url, user, password, '4', '150'],
            capture_output=True, text=True, check=True,
        )
        after_lock = lock_stats()
        stats = json.loads(p.stdout.strip())
        stats['round'] = r
        stats['row_lock_waits_delta'] = after_lock['Innodb_row_lock_waits'] - before_lock['Innodb_row_lock_waits']
        stats['row_lock_time_ms_delta'] = after_lock['Innodb_row_lock_time'] - before_lock['Innodb_row_lock_time']
        by_mode[mode].append(stats)
        label = 'existing_indexes' if mode == 'existing' else 'candidate_indexes'
        print(f"Write {label} round {r}: P50={stats['p50_ms']}ms P95={stats['p95_ms']}ms ops/s={stats['ops_per_sec']} lockWaits={stats['row_lock_waits_delta']}", flush=True)

    results = {}
    for mode, label in [('existing', 'existing_indexes'), ('candidate', 'candidate_indexes')]:
        round_runs = sorted(by_mode[mode], key=lambda x: x['round'])
        results[label] = {
            'index_sizes': sizes_by_mode[mode],
            'mean_median_ms': round(statistics.median(x['mean_ms'] for x in round_runs), 3),
            'p50_median_ms': round(statistics.median(x['p50_ms'] for x in round_runs), 3),
            'p95_median_ms': round(statistics.median(x['p95_ms'] for x in round_runs), 3),
            'p99_median_ms': round(statistics.median(x['p99_ms'] for x in round_runs), 3),
            'ops_per_sec_median': round(statistics.median(x['ops_per_sec'] for x in round_runs), 2),
            'rounds': round_runs,
        }

    # Restore all indexes cleanly on bench DB
    install_all_indexes(db)
    save_json(OUT_DIR / 'write-regression-100k.json', {'provenance': provenance_summary(), 'results': results})
    return results


def main():
    global OUT_DIR, BENCH_MODE
    parser = argparse.ArgumentParser()
    parser.add_argument('step', choices=['build', 'seed', 'verify', 'probe', 'perf', 'write', 'all'])
    parser.add_argument('--mode', choices=['real', 'simulated'], default='real',
                        help='real: C0/C1 run baseline-ref WAR+mappers, C2/C3 run candidate; simulated: single-WAR toggle')
    parser.add_argument('--baseline-ref', default=DEFAULT_BASELINE_REF,
                        help='Git commit/ref for real B2 baseline build (default: 9b2c0b1)')
    parser.add_argument('--out-dir', default=str(OUT_DIR),
                        help='Output directory for JSON/CSV artifacts (default: docs/approval/round2/c)')
    args = parser.parse_args()
    BENCH_MODE = args.mode
    OUT_DIR = Path(args.out_dir)
    if not OUT_DIR.is_absolute():
        OUT_DIR = ROOT / OUT_DIR

    if args.step in ('build', 'all'):
        build_war(baseline_ref=args.baseline_ref, mode=args.mode)
    if args.step == 'build':
        return

    seed()
    if args.step == 'seed':
        return
    if int(sql('SELECT @@performance_schema_max_sql_text_length')) < 4096:
        raise RuntimeError('Stop local demo before running Batch C benchmark')

    user = load_schema_info()
    if args.step in ('verify', 'all'):
        verify_equivalence(user)
    if args.step in ('probe', 'all'):
        probe_sql(user)
    if args.step in ('perf', 'all'):
        run_perf(user)
    if args.step in ('write', 'all'):
        run_write_regression(user)
    print('PASS bench_c', args.step, f'mode={BENCH_MODE}', flush=True)


if __name__ == '__main__':
    main()
