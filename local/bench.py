"""Local black-box list benchmark. No production URL, credentials or external services."""
import argparse, concurrent.futures as futures, json, math, os, secrets, shutil
import statistics, subprocess, threading, time
import tempfile, zipfile
from pathlib import Path
import requests
import run as local_env
from run import ROOT, DATA, database, sql, listening, mappers, ensure_task_indexes

DIR = DATA/'bench'
BASE = 'http://127.0.0.1:18084/it/'
LIST = 'bdap/bdapApp/list'
SIZES = [10000, 100000]

def save(path, data):
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2),encoding='utf8')

def snapshot(label, source):
    DIR.mkdir(exist_ok=True)
    subprocess.run([shutil.which('mvn.cmd'),'-B','-ntp','-Plocal','clean','package','-DskipTests'],
                   cwd=source,check=True)
    mappers(DIR/label, source)
    war = max((source/'bocit-admin/target').glob('bocit-admin-local-*.war'),key=lambda p:p.stat().st_mtime)
    shutil.copyfile(war,DIR/(label+'.war'))

def build_pair():
    if listening(8082) or listening(18084):
        raise RuntimeError('Stop the local app and benchmark before building')
    DIR.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(dir=DIR) as tmp:
        archive = Path(tmp)/'baseline.zip'
        subprocess.run(['git','archive','--format=zip','-o',str(archive),
                        'b1c9206be3bfabb9a1cf8468434ed191564b5b3a'],check=True)
        with zipfile.ZipFile(archive) as z:
            z.extractall(tmp)
        snapshot('before', Path(tmp))
    snapshot('after', ROOT)

def seed():
    if (DIR/'schemas.json').exists():
        raise RuntimeError('Benchmark already initialized. Use a fresh directory for a new pair.')
    database(benchmark=True)
    if int(sql('SELECT @@performance_schema_max_sql_text_length')) < 4096:
        raise RuntimeError('Stop local demo before initializing the benchmark.')
    run_id = secrets.token_hex(5)
    user = 'bench_'+run_id
    password = secrets.token_hex(24)
    (DIR/'db.key').write_text(password)
    sql(f"CREATE USER '{user}'@'localhost' IDENTIFIED BY '{password}'")
    for n in SIZES:
        db = user+'_'+str(n)
        sql(f'CREATE DATABASE {db} CHARACTER SET utf8mb4')
        for path in ['sql/ry_20190401.sql','sql/quartz.sql','local/demo.sql','local/activiti.sql','local/bench_data.sql']:
            sql(f'SET @size={n};\n'+Path(path).read_text(encoding='utf-8-sig'),db)
        local_env.ensure_approval_columns(db)
        sql(f"GRANT SELECT,INSERT,UPDATE,DELETE,EXECUTE ON {db}.* TO '{user}'@'localhost'")
        print(db,sql('SELECT (SELECT COUNT(*) FROM bdap_app),(SELECT COUNT(*) FROM bdap_comment)',db))
    save(DIR/'schemas.json',{'user':user})

def server(label,db,user):
    if listening(18084):
        raise RuntimeError('Port 18084 already occupied')
    url = f'jdbc:mysql://127.0.0.1:{local_env.DBPORT}/{db}?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai&characterEncoding=UTF-8'
    cmd = ['java','-Xmx512m','-Dfile.encoding=UTF-8','-Dspring.profiles.active=local',
           '-jar',str(DIR/(label+'.war')),'--server.port=18084','--bocit.recovery.enabled=false','--server.address=127.0.0.1',
           '--spring.datasource.druid.master.url='+url,'--spring.datasource.druid.master.username='+user,
           '--mybatis.mapperLocations=file:./.local/bench/'+label+'/**/*Mapper.xml']
    with (DIR/f'{label}.log').open('wb') as log:
        p = subprocess.Popen(cmd,env=dict(os.environ, BOCIT_LOCAL_DB_PASSWORD=(DIR/'db.key').read_text(),
                BOCIT_WORKFLOW_TOKEN=secrets.token_hex(24)), stdout=log,stderr=subprocess.STDOUT,
                creationflags=subprocess.CREATE_NO_WINDOW)
    for _ in range(90):
        if p.poll() is not None:
            break
        if listening(18084):
            return p
        time.sleep(1)
    p.terminate()
    raise RuntimeError('See .local/bench/'+label+'.log')

def session():
    s=requests.Session()
    s.trust_env=False
    r=s.post(BASE+'login',data=dict(username='reviewer',password='BocitDemo8!',rememberMe='false'),timeout=20)
    assert r.json()['code']==0, r.text[:200]
    s.get(BASE+'index',timeout=20).raise_for_status()
    s.get(BASE+'bdap/bdapApp/pending',timeout=20).raise_for_status()
    return s

def page(s,kind,size,num=1):
    r=s.post(BASE+LIST+kind,data=dict(pageNum=num,pageSize=size,orderByColumn='submittedTime',isAsc='desc'),timeout=30)
    r.raise_for_status()
    data=r.json()
    if data.get('code')!=0 or not isinstance(data.get('rows'),list):
        raise ValueError(r.text[:200])
    return data

def digests(db):
    result = sql(f"""SELECT DIGEST, COUNT_STAR, SUM_ROWS_EXAMINED, HEX(QUERY_SAMPLE_TEXT)
        FROM performance_schema.events_statements_summary_by_digest
        WHERE SCHEMA_NAME='{db}' AND DIGEST_TEXT LIKE 'SELECT%'""")
    out={}
    for line in filter(None,result.splitlines()):
        key,count,rows,sample=line.split('\t')
        statement = ' '.join(bytes.fromhex(sample).decode().split())
        if 'bdap_app' in statement.lower() or 'where u.user_id =' in statement.lower():
            out[key] = (int(count),int(rows),statement)
    return out

def probe(db,client,kind,size):
    before=digests(db)
    resp=page(client,kind,size)
    queries=[]
    for key,(count,rows,text) in digests(db).items():
        c,r,*_=before.get(key,(0,0))
        if count>c:
            queries.append({'calls':count-c,'examined':rows-r,'sql':text})
    assert queries, 'No query samples, check performance_schema'
    return dict(kind=kind,size=size,total=resp['total'],ids=[r['id'] for r in resp['rows']],queries=queries)

def loadcase(clients,kind,size,workers,n,label):
    samples=[]
    warm=threading.Barrier(workers+1)
    go=threading.Event()
    reps=120 if workers==1 else 20
    def worker(j):
        client=clients[j]
        for i in range(24//workers):
            page(client,kind,size,1+i%4)
        warm.wait(timeout=120)
        go.wait(timeout=120)
        for i in range(reps):
            num=(1,2,5,10)[(i+j)%4]
            begin=time.perf_counter()
            try:
                data=page(client,kind,size,num)
                ms=1000*(time.perf_counter()-begin)
                rows=data['rows']
                total=n//10 if kind=='Processed' else n*8//100
                valid=len(rows)==size and data['total']==total
                samples.append((num,round(ms,3),len(rows),int(valid),''))
            except Exception as e:
                samples.append((num,round(1000*(time.perf_counter()-begin),3),0,0,type(e).__name__))
    with futures.ThreadPoolExecutor(max_workers=workers) as pool:
        jobs=[pool.submit(worker,j) for j in range(workers)]
        try:
            warm.wait(timeout=120)
        finally:
            start=time.perf_counter()
            go.set()
        for job in jobs:
            job.result()
        seconds=time.perf_counter()-start
    values=sorted(v[1] for v in samples)
    result=dict(phase=label,apps=n,kind=kind,pageSize=size,clients=workers,requests=len(values),
                errors=sum(bool(s[4]) for s in samples),correct=sum(s[3] for s in samples),
                mean=round(statistics.mean(values),2),p50=round(statistics.median(values),2),
                p95=round(values[math.ceil(.95*len(values))-1],2),p99=round(values[math.ceil(.99*len(values))-1],2),
                rps=round(len(values)/seconds,2),seconds=round(seconds,4))
    print(result)
    return dict(summary=result,samples=samples)

def measure(label,n,db):
    clients=[session() for _ in range(8)]
    client=clients[0]
    output=DIR/f'{label}-{n}.json'
    data={'probes':[],'load':[]}
    for kind in ('Pending','Processed'):
        page(client,kind,20)
        for size in (20,50):
            check=probe(db,client,kind,size)
            print(kind,size,'total',check['total'],'rows',len(check['ids']),'SQL',sum(x['calls'] for x in check['queries']))
            data['probes'].append(check)
            for stmt in check['queries']:
                if size==20:
                    stmt['plan']=sql('EXPLAIN '+stmt['sql'],db).splitlines()
            save(output,data)
    for workers in ([1,8] if n==10000 else [8]):
        for kind in ('Pending','Processed'):
            for size in (20,50):
                data['load'].append(loadcase(clients,kind,size,workers,n,label))
                save(output,data)
    for s in clients:
        s.close()

def visibility(db, visible):
    # A repeat run must not give the baseline the optimized indexes.
    import re
    if not re.fullmatch(r'bench_[0-9a-f]{10}_(10000|100000)', db):
        raise ValueError('Not a benchmark schema')
    state = 'VISIBLE' if visible else 'INVISIBLE'
    for table,index in [('bdap_app','ix_app_pending'),('bdap_comment','ix_comment_review')]:
        if sql(f"SHOW INDEX FROM {table} WHERE Key_name='{index}'",db):
            sql(f'ALTER TABLE {table} ALTER INDEX {index} {state}',db)

def run(label,n):
    user=json.loads((DIR/'schemas.json').read_text())['user']
    db=user+'_'+str(n)
    if label=='after':
        ensure_task_indexes(db)
        visibility(db, True)
        sql('ANALYZE TABLE bdap_app, bdap_comment',db)
    else:
        visibility(db, False)
    try:
        p=server(label,db,user)
        try:
            measure(label,n,db)
        finally:
            p.terminate()
            p.wait(timeout=20)
    finally:
        if label=='before':
            visibility(db, True)

def main():
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument('step',choices=['seed','build','before','after','pair'])
    cli.add_argument('--size',type=int,choices=SIZES)
    args = cli.parse_args()
    if args.step in ('build','pair'):
        build_pair()
        if args.step=='build':
            return
    if not (DIR/'schemas.json').exists():
        seed()
    else:
        database(benchmark=True)
    if args.step=='seed':
        return
    if int(sql('SELECT @@performance_schema_max_sql_text_length')) < 4096:
        raise RuntimeError('Stop the demo database before the benchmark.')
    for label in (['before','after'] if args.step=='pair' else [args.step]):
        for n in ([args.size] if args.size else SIZES):
            run(label,n)

if __name__=='__main__':
    main()
