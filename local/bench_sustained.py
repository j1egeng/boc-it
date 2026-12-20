"""Fixed-time comparison on the 100k synthetic schema only. Requires a completed pair."""
import json, math, re, statistics, time, threading
from concurrent.futures import ThreadPoolExecutor
from bench import DIR, page, server, session, sql, save, visibility
from run import database, listening

CLIENTS = 16
DURATION = 30

def run_case(label, db, user):
    app = server(label, db, user)
    try:
        clients = [session() for _ in range(CLIENTS)]
        start = threading.Event()
        ready = threading.Barrier(CLIENTS + 1, timeout=90)
        results = []
        # Each connection alternates both endpoints; each sees all four pages.
        def work(i):
            s = clients[i]
            seq = [(('Pending','Processed')[(j+i)%2], (1,2,5,10)[(j//2+i)%4]) for j in range(8)]
            for kind, num in seq:
                page(s,kind,50,num)
            ready.wait()
            if not start.wait(timeout=60):
                raise RuntimeError('Worker synchronization timeout')
            idx = 0
            while time.perf_counter() < deadline:
                kind, num = seq[idx%8]
                idx += 1
                t = time.perf_counter()
                try:
                    data = page(s,kind,50,num)
                    ms = 1000*(time.perf_counter()-t)
                    expected = 8000 if kind=='Pending' else 10000
                    count = len(data['rows'])
                    valid = data['total']==expected and count==50
                    results.append((kind, num, round(ms,3), count, int(valid), ''))
                except Exception as exc:
                    results.append((kind, num, round(1000*(time.perf_counter()-t),3), 0, 0, type(exc).__name__))
        with ThreadPoolExecutor(max_workers=CLIENTS) as pool:
            jobs = [pool.submit(work,i) for i in range(CLIENTS)]
            ready.wait()
            t0 = time.perf_counter()
            deadline = t0 + DURATION
            start.set()
            for j in jobs:
                j.result()
            elapsed = time.perf_counter() - t0
        summary = []
        for k in ['Pending','Processed','Mixed']:
            rows = [r for r in results if k=='Mixed' or r[0]==k]
            values = sorted(r[2] for r in rows)
            stats = dict(phase=label,apps=100000,kind=k,pageSize=50,clients=CLIENTS,requests=len(rows),
                         errors=sum(bool(r[5]) for r in rows),correct=sum(r[4] for r in rows),
                         mean=round(statistics.mean(values),2),p50=round(statistics.median(values),2),
                         p95=round(values[math.ceil(.95*len(values))-1],2),
                         p99=round(values[math.ceil(.99*len(values))-1],2),
                         rps=round(len(rows)/elapsed,2),seconds=round(elapsed,4))
            summary.append(stats)
            print(stats, flush=True)
        save(DIR/f'{label}-mixed.json',dict(summary=summary,samples=results))
    finally:
        app.terminate()
        app.wait(timeout=20)

def compare():
    user=json.loads((DIR/'schemas.json').read_text())['user']
    assert re.fullmatch('bench_[0-9a-f]{10}',user)
    db=user+'_100000'
    if listening(18084):
        raise RuntimeError('Benchmark port occupied')
    assert sql('SELECT count(*) FROM bdap_app',db)=='100000'
    try:
        visibility(db,False)
        run_case('before',db,user)
    finally:
        visibility(db,True)
    run_case('after',db,user)

if __name__=='__main__':
    database(benchmark=True)
    compare()
