"""Windows launcher for the isolated BOC IT review environment."""
from pathlib import Path
import os, re, secrets, shutil, socket, subprocess as sp, sys, time, urllib.request, json

ROOT = Path(__file__).resolve().parents[1]
os.chdir(ROOT)
DATA = Path(os.environ['BOCIT_DATA_DIR']).resolve() if os.environ.get('BOCIT_DATA_DIR') else (ROOT / '.local')
DATA.mkdir(parents=True, exist_ok=True)
URL = 'http://127.0.0.1:8082/it/login'
PORT_FILE = DATA/'mysql.port'
DBPORT = int(PORT_FILE.read_text()) if PORT_FILE.exists() else 13306

def listening(port):
    with socket.socket() as s:
        return s.connect_ex(('127.0.0.1', port)) == 0

def launch(name, args, env=None):
    with (DATA / (name+'.log')).open('wb') as log:
        p = sp.Popen(args, stdout=log, stderr=sp.STDOUT, stdin=sp.DEVNULL,
                     creationflags=sp.CREATE_NO_WINDOW, env=env)
    (DATA / (name+'.pid')).write_text(str(p.pid))
    return p

def sql(query, database=None):
    cmd = ['mysql','--no-defaults','-h127.0.0.1',f'-P{DBPORT}',
           '-uroot','--default-character-set=utf8mb4','-BN']
    if database:
        cmd.append(database)
    result = sp.run(cmd, input=query.encode(), capture_output=True,
                    env=dict(os.environ, MYSQL_PWD=(DATA/'root.key').read_text()))
    if result.returncode:
        raise RuntimeError(result.stderr.decode('utf8','replace')[:500])
    return result.stdout.decode().strip()

def database(*, benchmark=False):
    global DBPORT
    # Windows can reserve 13306 after a restart. Keep all local clients on the same port.
    if not listening(DBPORT):
        with socket.socket() as probe:
            try:
                probe.bind(('127.0.0.1', DBPORT))
            except OSError:
                probe.bind(('127.0.0.1', 0))
                DBPORT = probe.getsockname()[1]
        PORT_FILE.write_text(str(DBPORT))
    print('Local MySQL port:', DBPORT)
    base = Path(shutil.which('mysqld')).parent.parent
    # MySQL 8 on Windows can truncate non-ASCII datadir names.
    if str(DATA).isascii():
        link = DATA
    else:
        import _winapi, hashlib
        suffix = '' if DATA.resolve() == (ROOT / '.local').resolve() else '-' + hashlib.sha256(str(DATA.resolve()).encode('utf-8')).hexdigest()[:8]
        link = next(p for p in DATA.parents if str(p).isascii())/('.bocit-local' + suffix)
        if not link.exists():
            _winapi.CreateJunction(str(DATA), str(link))
        if link.resolve() != DATA.resolve():
            raise RuntimeError('Local database junction is already used by another project')
    db = link/'mysql'
    cmd = [str(base/'bin/mysqld.exe'),'--no-defaults','--console',
           '--basedir='+str(base),'--datadir='+str(db),'--mysqlx=OFF',
           '--bind-address=127.0.0.1',f'--port={DBPORT}','--skip-log-bin',
           '--secure-file-priv=NULL','--innodb-buffer-pool-size=64M']
    if benchmark:
        cmd.append('--performance-schema-max-sql-text-length=4096')
    init = link/'first.sql'
    if not listening(DBPORT):
        if not db.exists():
            for key in ['root.key','app.key']:
                (DATA/key).write_text(secrets.token_hex(24))
            init.write_text("ALTER USER 'root'@'localhost' IDENTIFIED BY '"+(DATA/'root.key').read_text()+"';\n")
            with (DATA/'initialize.log').open('wb') as log:
                sp.run(cmd+['--initialize-insecure'], stdout=log, stderr=sp.STDOUT, check=True)
        if init.exists():
            cmd.append('--init-file='+str(init))
        proc = launch('database',cmd)
        for _ in range(160):
            if proc.poll() is not None:
                raise RuntimeError('MySQL failed. See .local/database.log')
            if listening(DBPORT):
                break
            time.sleep(.25)
    if Path(sql('SELECT @@datadir')).resolve() != db.resolve():
        raise RuntimeError(f'Port {DBPORT} is in use by a different MySQL instance.')
    init.unlink(missing_ok=True)
    if not sql("SHOW DATABASES LIKE 'bocit_local'"):
        print("Installing the local demo database...")
        sql("CREATE DATABASE bocit_local CHARACTER SET utf8mb4;")
        for path in ['sql/ry_20190401.sql','sql/quartz.sql','local/demo.sql']:
            sql(Path(path).read_text(encoding='utf-8-sig'), 'bocit_local')
        sql("CREATE USER 'bocit'@'localhost' IDENTIFIED BY '"+(DATA/'app.key').read_text()+"';"
            "GRANT SELECT,INSERT,UPDATE,DELETE,EXECUTE ON bocit_local.* TO 'bocit'@'localhost';")
        (DATA/'ready').touch()
    if not (DATA/'ready').exists():
        raise RuntimeError('Incomplete database setup. Existing data was preserved.')

def ensure_task_indexes(db):
    for statement in Path('local/task_indexes.sql').read_text(encoding='utf8').splitlines():
        if not statement.startswith('CREATE INDEX '):
            continue
        _, _, index, _, table, *_ = statement.split()
        if not sql(f"SHOW INDEX FROM {table} WHERE Key_name='{index}'", db):
            sql(statement, db)

def ensure_index_statements(db, statements):
    for statement in statements:
        if not statement.startswith('CREATE INDEX '):
            continue
        _, _, index, _, table, *_ = statement.split()
        if not sql(f"SHOW INDEX FROM {table} WHERE Key_name='{index}'", db):
            sql(statement, db)

def ensure_index_policy_table(db):
    sql(
        "CREATE TABLE IF NOT EXISTS bdap_index_policy ("
        "policy_key VARCHAR(32) NOT NULL PRIMARY KEY, "
        "mode VARCHAR(32) NOT NULL, "
        "updated_at DATETIME NOT NULL"
        ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4",
        db,
    )

def get_persisted_index_policy(db):
    ensure_index_policy_table(db)
    val = sql("SELECT mode FROM bdap_index_policy WHERE policy_key='task_list'", db).strip()
    return val if val in ('c3', 'baseline') else None

def set_persisted_index_policy(db, mode):
    assert mode in ('c3', 'baseline'), f'Unsupported index policy: {mode}'
    ensure_index_policy_table(db)
    sql(
        f"INSERT INTO bdap_index_policy(policy_key, mode, updated_at) VALUES ('task_list', '{mode}', NOW()) "
        f"ON DUPLICATE KEY UPDATE mode=VALUES(mode), updated_at=VALUES(updated_at)",
        db,
    )

def reconcile_task_indexes(db, requested_policy=None):
    """Apply and persist the selected index policy AFTER required columns (e.g. owner_id) exist.

    - Always preserves ix_comment_review and all business rows.
    - Creates target indexes BEFORE removing superseded indexes.
    - Persists policy in bdap_index_policy so rollbacks survive restarts without churn.
    """
    ensure_approval_columns(db)
    if requested_policy is not None:
        if requested_policy not in ('c3', 'baseline'):
            raise ValueError(f'Invalid --index-policy value: {requested_policy} (expected c3 or baseline)')
        mode = requested_policy
        set_persisted_index_policy(db, mode)
    else:
        mode = get_persisted_index_policy(db)
        if mode is None:
            mode = 'c3'
            set_persisted_index_policy(db, mode)

    base_stmts = [s.strip() for s in Path('local/task_indexes.sql').read_text(encoding='utf8').splitlines() if s.strip().startswith('CREATE INDEX ')]
    comment_stmts = [s for s in base_stmts if ' ON bdap_comment ' in s]
    pending_legacy_stmts = [s for s in base_stmts if ' ON bdap_app ' in s]
    c_stmts = [s.strip() for s in Path('local/query_indexes_c.sql').read_text(encoding='utf8').splitlines() if s.strip().startswith('CREATE INDEX ')]

    # Always keep ix_comment_review present in both policies.
    ensure_index_statements(db, comment_stmts)

    if mode == 'c3':
        # Install candidate indexes first, then drop superseded ix_app_pending only if present.
        ensure_index_statements(db, c_stmts)
        if sql("SHOW INDEX FROM bdap_app WHERE Key_name='ix_app_pending'", db):
            sql("DROP INDEX ix_app_pending ON bdap_app", db)
    else:
        # Install baseline ix_app_pending first, then drop candidate indexes only if present.
        ensure_index_statements(db, pending_legacy_stmts)
        for idx in ('ix_app_pending_c', 'ix_app_processing_c'):
            if sql(f"SHOW INDEX FROM bdap_app WHERE Key_name='{idx}'", db):
                sql(f"DROP INDEX {idx} ON bdap_app", db)
    print('Index policy:', mode)
    return mode

def parse_option(prefix):
    for arg in sys.argv[1:]:
        if arg.startswith(prefix):
            return arg.split('=', 1)[1].strip().lower()
    return None

def ensure_approval_columns(db):
    for column, kind in [('task_id','VARCHAR(100)'), ('owner_id','BIGINT')]:
        if not sql(f"SHOW COLUMNS FROM bdap_app LIKE '{column}'", db):
            sql(f"ALTER TABLE bdap_app ADD COLUMN {column} {kind}", db)

def migrate_approvals():
    db = 'bocit_local'
    ensure_approval_columns(db)
    sql(Path('local/approval.sql').read_text(encoding='utf8'), db)
    sql(Path('local/recovery.sql').read_text(encoding='utf8'), db)
    sql(Path('local/notifications.sql').read_text(encoding='utf8'), db)
    sql(Path('local/rereview.sql').read_text(encoding='utf8'), db)
    # Only bind legacy rows to a matching live engine task and unambiguous owner.
    sql("""UPDATE bdap_app a JOIN bocit_workflow.ACT_RU_TASK t
           ON t.PROC_INST_ID_=a.execution_id AND t.TASK_DEF_KEY_=a.task AND t.ASSIGNEE_=a.assignee
           SET a.task_id=t.ID_ WHERE a.task_id IS NULL AND a.status IN ('p','r','rt');
           UPDATE bdap_app a JOIN (SELECT user_name, MIN(user_id) AS uid FROM sys_user
           WHERE del_flag='0' GROUP BY user_name HAVING COUNT(*)=1) u ON u.user_name=a.owner
           SET a.owner_id=u.uid WHERE a.owner IS NOT NULL AND a.owner_id IS NULL AND a.task_id IS NOT NULL""", db)

def mappers(destination=DATA/'mapper', source=ROOT):
    # Adapt only generated local copies. Production SQL Server mappers stay intact.
    for path in source.glob('bocit-*/src/main/resources/mapper/**/*Mapper.xml'):
        out = destination/path.parent.name/path.name
        out.parent.mkdir(parents=True,exist_ok=True)
        s = path.read_text(encoding='utf-8-sig')
        s = re.sub(r'GETDATE\(\)', 'NOW()', s, flags=re.I)
        s = re.sub(r'ISNULL\(', 'IFNULL(', s, flags=re.I)
        s = re.sub(r"format\(([\w.]+),'yyyy-MM-dd'\)",r'DATE(\1)',s,flags=re.I)
        s = re.sub(r'convert\(varchar, (#[^,]+), 23\)',r'DATE(\1)',s,flags=re.I)
        s = re.sub(r'MERGE into sys_user_online.*?WHEN NOT MATCHED THEN\s+INSERT ', 'REPLACE INTO sys_user_online ',s,flags=re.S)
        if 'select top 1' in s:
            s = s.replace('select top 1','select').replace('order by created_time desc','order by created_time desc limit 1',1)
        out.write_text(s,encoding='utf8')

def workflow(jar):
    if not sql("SELECT id FROM bdap_business WHERE wf_model_id='it-OPERATION-PLUS'",'bocit_local'):
        sql(Path('local/activiti.sql').read_text(encoding='utf8'), 'bocit_local')
    key = DATA/'engine.key'
    if not key.exists():
        key.write_text(secrets.token_hex(24))
    sql("CREATE DATABASE IF NOT EXISTS bocit_workflow CHARACTER SET utf8mb4;"
        "CREATE USER IF NOT EXISTS 'bocit_engine'@'localhost' IDENTIFIED BY '"+key.read_text()+"';"
        "GRANT ALL ON bocit_workflow.* TO 'bocit_engine'@'localhost';")
    token = secrets.token_hex(32)
    proc = launch('engine',['java','-Xmx384m','-Dfile.encoding=UTF-8','-Djava.awt.headless=true',
                            '-jar',str(jar)],dict(os.environ,BOCIT_DB_PORT=str(DBPORT),BOCIT_ENGINE_PASSWORD=key.read_text(),
                                                   BOCIT_WORKFLOW_TOKEN=token))
    for _ in range(100):
        if proc.poll() is not None:
            break
        try:
            with urllib.request.urlopen('http://127.0.0.1:18083/boc-core/workflow/ready',timeout=2) as r:
                if len(json.load(r)) == 3:
                    return token
        except OSError:
            pass
        time.sleep(1)
    raise RuntimeError('Workflow failed. See .local/engine.log')

def start():
    if listening(8082):
        raise RuntimeError('Port 8082 already active. Check '+URL)
    wars = sorted(Path('bocit-admin/target').glob('bocit-admin-local-*.war'))
    if not wars or '--build' in sys.argv:
        sp.run([shutil.which('mvn.cmd'),'-B','-ntp','-Plocal','clean','package','-DskipTests'],check=True)
        wars = sorted(Path('bocit-admin/target').glob('bocit-admin-local-*.war'))
    if listening(18083):
        raise RuntimeError('Port 18083 is in use. Check the workflow service.')
    jar = Path('boc-core-workflow/target/boc-core-workflow.jar')
    if not jar.exists() or '--build' in sys.argv:
        sp.run([shutil.which('mvn.cmd'),'-B','-ntp','-f','boc-core-workflow/pom.xml','clean','package'],check=True)
    database()
    mappers()
    token = workflow(jar)
    migrate_approvals()
    requested_policy = parse_option('--index-policy=') or (os.environ.get('BOCIT_INDEX_POLICY') or '').strip().lower() or None
    reconcile_task_indexes('bocit_local', requested_policy)
    args = ['java','-Xmx512m','-Dfile.encoding=UTF-8','-Dspring.profiles.active=local']
    for name in ['workflowPath','outputPath','attachmentPath']:
        (DATA/name).mkdir(exist_ok=True)
        path_val = ('.local/' + name) if DATA.resolve() == (ROOT / '.local').resolve() else str(DATA/name)
        args.append('-Dbocit.'+name+'='+path_val)
    if DATA.resolve() != (ROOT / '.local').resolve():
        (DATA/'files').mkdir(exist_ok=True)
        args.append('-Dbocit.profile=' + str(DATA/'files') + '/')
        args.append('-Dmybatis.mapperLocations=file:' + (DATA/'mapper').as_posix() + '/**/*Mapper.xml')
    deferred_opt = parse_option('--deferred-join=')
    if deferred_opt in ('true', 'false'):
        args.append('-Dbocit.query.deferred-join=' + deferred_opt)
    rereview_opt = parse_option('--rereview-enabled=')
    if rereview_opt is None:
        env_val = (os.environ.get('BOCIT_REREVIEW_ENABLED') or '').strip().lower()
        rereview_opt = env_val if env_val else None
    if rereview_opt is not None:
        if rereview_opt not in ('true', 'false'):
            raise ValueError(f'Invalid --rereview-enabled value: {rereview_opt} (expected true or false)')
        args.append('-Dbocit.approval.rereview.enabled=' + rereview_opt)
    if '--recovery-test' in sys.argv:
        args.extend(['-Dbocit.workflow.port=18085','-Dbocit.workflow.timeout=1800'])
    elif '--short-tx-test' in sys.argv:
        args.extend(['-Dbocit.workflow.port=18085','-Dbocit.workflow.timeout=2500',
                     '-Dbocit.approval.test-barrier-port=18086'])
    elif '--b1-test' in sys.argv:
        args.extend(['-Dbocit.workflow.port=18085','-Dbocit.workflow.timeout=6000'])
    elif '--b2-test' in sys.argv:
        args.extend(['-Dbocit.workflow.port=18085','-Dbocit.workflow.timeout=12000'])
    proc = launch('app',args+['-jar',str(wars[-1])],dict(os.environ,BOCIT_DB_PORT=str(DBPORT),BOCIT_LOCAL_DB_PASSWORD=(DATA/'app.key').read_text(),
                                                         BOCIT_WORKFLOW_TOKEN=token))
    for _ in range(120):
        if proc.poll() is not None:
            break
        try:
            with urllib.request.urlopen(URL,timeout=2) as r:
                if b'name="username"' in r.read():
                    print('Ready:',URL)
                    return
        except OSError:
            pass
        time.sleep(1)
    raise RuntimeError('Startup failed. Check .local/app.log')


def app_running(stop=False, name='app'):
    pidfile = DATA/(name+'.pid')
    if not pidfile.exists():
        return False
    pid = int(pidfile.read_text())
    # Check the stored process ID and the local WAR before terminating anything.
    query = f"$p=Get-CimInstance Win32_Process -Filter 'ProcessId={pid}';" + """
    if (!$p -or $p.Name -ne 'java.exe' -or $p.CommandLine -notlike '*-Dspring.profiles.active=local *bocit-admin-local-*.war*') {exit 3}
    """
    if name == 'engine':
        query = query.replace('*-Dspring.profiles.active=local *bocit-admin-local-*.war*',
                              '*-Djava.awt.headless=true *boc-core-workflow.jar*')
    if stop:
        query += "Stop-Process -Id $p.ProcessId -ErrorAction Stop; Wait-Process -Id $p.ProcessId -Timeout 15 -ErrorAction SilentlyContinue; exit 0"
    code = sp.run(['powershell.exe','-NoProfile','-NonInteractive','-Command',query]).returncode
    if code not in (0,3):
        raise RuntimeError('Could not check the local Java process.')
    return code == 0

def stop():
    app_running(stop=True)
    app_running(stop=True, name='engine')
    if listening(DBPORT):
        if Path(sql('SELECT @@datadir')).resolve() != (DATA/'mysql').resolve():
            raise RuntimeError('Another server is using the database port')
        sql('SHUTDOWN')
        for _ in range(100):
            if not listening(DBPORT):
                break
            time.sleep(.2)
        if listening(DBPORT):
            raise RuntimeError('Database shutdown timed out')
        time.sleep(2)
    print('BOC IT local demo stopped.')

if __name__ == '__main__':
    if '--stop' in sys.argv:
        stop()
    elif app_running():
        if '--build' in sys.argv or not listening(8082) or not listening(18083):
            raise RuntimeError('Local Java is active. Run stop-local.cmd first.')
        print('Already running:',URL)
    else:
        start()
