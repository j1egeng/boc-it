"""Check pagination against an independent oracle for local/bench_data.sql."""
import json
import requests
from bench import DIR, BASE, LIST, page, server, sql


def login():
    client = requests.Session()
    client.trust_env = False
    response = client.post(BASE+'login', data=dict(username='reviewer', password='BocitDemo8!',rememberMe='false'), timeout=15)
    assert response.json()['code'] == 0
    return client


def check(n=10000):
    user=json.loads((DIR/'schemas.json').read_text())['user']
    db=user+'_'+str(n)
    process=server('after',db,user)
    try:
        # Intentionally no GET /index or permission warmup before the first list.
        with login() as s:
            eligible = [i for i in range(n,0,-10) if i%50]
            done = list(range(n-6,0,-10))
            for kind,ids in [('Pending',eligible), ('Processed',done)]:
                for size in (20,50,37):
                    got = []
                    for num in range(1, (len(ids)+size-1)//size+1):
                        data = page(s,kind,size,num)
                        assert data['total']==len(ids), (kind, num, data['total'])
                        rows = data['rows']
                        assert [r['id'] for r in rows] == ids[(num-1)*size:num*size]
                        for r in rows:
                            if kind == 'Pending':
                                assert r['appCreatedBy']!=2
                            else:
                                name = 'Local Reviewer' if r['id']%20==4 else 'Reviewer B'
                                assert r['params']['checker']==name
                            got.append(r['id'])
                    assert got == ids
                    print(kind, size, 'OK', len(ids),'rows including last page')
                asc=s.post(BASE+LIST+kind,data=dict(pageNum=1,pageSize=20,orderByColumn='refNo',isAsc='asc'),timeout=15).json()
                assert [r['id'] for r in asc['rows']]==list(reversed(ids))[:20]
                by_business=s.post(BASE+LIST+kind,data=dict(pageNum=1,pageSize=20,orderByColumn='params.bizName',isAsc='desc'),timeout=15).json()
                assert [r['id'] for r in by_business['rows']]==ids[:20]
            assert page(s,'Processing',20)['total']==n//10
        print('Cold authorization, listProcessing, refNo, business name: PASS')
    finally:
        process.terminate()
        process.wait(timeout=20)


if __name__=='__main__':
    check()
