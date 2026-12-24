"""Run against the loopback demo. Every assertion targets newly created fictional applications."""
from concurrent.futures import ThreadPoolExecutor
from threading import Barrier
import requests

from run import sql
from verify_workflow import (BASE, APP, sessions, rows, current, operation, request, snapshot,
                             submit, claim, review, history, form)

CHECKERS = ('reviewer', 'reviewer2')

def db(query):
    return sql(query, 'bocit_local')

def call(user, path, data=None, **kwargs):
    # Independent HTTP clients also allow simultaneous clicks from the same login.
    with requests.Session() as session:
        session.trust_env = False
        session.cookies.update(sessions[user].cookies)
        response = session.post(BASE+APP+path, data=data, timeout=20, **kwargs)
        response.raise_for_status()
        result = response.json()
        assert 'code' in result, result
        return result

def deny(user, path, data, reason, **kwargs):
    result = call(user, path, data, **kwargs)
    assert result['code'] != 0 and reason in result['msg'], result

def race(*calls):
    gate = Barrier(len(calls))
    def fire(args):
        gate.wait(timeout=8)
        return call(*args)
    with ThreadPoolExecutor(len(calls)) as pool:
        return list(pool.map(fire, calls))

def evidence(i):
    # Read both schemas independently of the HTTP responses.
    query = f"""SELECT a.version, a.status, IFNULL(a.owner_id,0),
        (SELECT COUNT(*) FROM bdap_operation WHERE app_id=a.id),
        (SELECT COUNT(*) FROM bdap_comment WHERE app_id=a.id),
        (SELECT COUNT(*) FROM bdap_form_qn_ans WHERE app_id=a.id),
        (SELECT COUNT(*) FROM bocit_workflow.ACT_HI_TASKINST WHERE PROC_INST_ID_=a.execution_id),
        (SELECT COUNT(*) FROM bocit_workflow.ACT_RU_TASK WHERE PROC_INST_ID_=a.execution_id),
        (SELECT COUNT(*) FROM bocit_workflow.ACT_RU_TASK WHERE PROC_INST_ID_=a.execution_id AND ID_=a.task_id)
        FROM bdap_app a WHERE a.id={int(i)}"""
    version, status, *rest = db(query).split()
    return (int(version), status, *map(int,rest))

def competition(rounds):
    for _ in range(rounds):
        key = operation()
        i = submit(1,key=key)
        assert submit(1,key=key) == i
        row = current(i)
        before = evidence(i)
        assert before == (1,'p',0,1,1,2,2,1,1), before
        for user in CHECKERS:
            for view in ('detail', 'detail-view', 'quick-view'):
                assert '本地流程验收' in request(user,APP+f'{view}/{i}')
        assert evidence(i) == before
        attempts = [(u,f'claim/{i}',snapshot(row)) for u in CHECKERS]
        results = race(*attempts)
        assert sorted(r['code']==0 for r in results)==[False,True],results
        winner = next(n for n,r in enumerate(results) if r['code']==0)
        assert '任务已变更' in results[1-winner]['msg'], results
        user, other = CHECKERS[winner], CHECKERS[1-winner]
        assert call(*attempts[winner])['code']==0
        deny(other,*attempts[winner][1:],'操作号')
        owner = (2,43)[winner]
        assert evidence(i) == (2,'p',owner,2,1,2,2,1,1)
        assert all(r['id']!=i for r in rows(other,'listProcessing'))
        claimed = current(i,user,'listProcessing')
        data = dict(snapshot(claimed), **{'3':'同意'})
        path = f'submit-check-form/{i}/1/2'
        deny(other,path,data,'领取人')
        deny(other,f'release/{i}',snapshot(claimed),'领取人')
        deny(user,path,dict(data,version=1),'任务已变更')
        deny(user,path,dict(data,taskId='old'),'任务已变更')
        deny(user,path,dict(data,**{'4':'越权字段'}),'字段')
        assert evidence(i) == (2,'p',owner,2,1,2,2,1,1)
        results = race(*[(user,path,data)]*4)
        done_now = sum(1 for r in results if r['code'] == 0 and r['data'] == i)
        pending_now = sum(1 for r in results if r.get('state') == 'PENDING' and r.get('requestId') == data['requestId'])
        assert done_now >= 1 and done_now + pending_now == 4, results
        if pending_now:
            resolved = request(user, APP + 'recovery/' + data['requestId'])['data']
            assert resolved['state'] == 'DONE' and resolved['app_id'] == i, resolved
        deny(user,path,dict(data,**{'3':'不同的意见'}),'操作号')
        deny(user,path,dict(data,requestId=operation()),'任务已变更')
        assert evidence(i) == (3,'c',0,3,2,3,2,0,0), evidence(i)
        print(f'#{i} winner={user} claims=1/2 duplicate replies=4/4 (done={done_now},pending={pending_now}) approvals=1',flush=True)

def permissions():
    i = submit(1,user='reviewer')
    row = current(i,'reviewer','list')
    deny('reviewer',f'claim/{i}',snapshot(row),'无权领取')
    deny('lead',f'claim/{i}',snapshot(row),'无权领取')
    deny('outside',f'claim/{i}',snapshot(row),'无权领取')
    for user in ('lead','outside'):
        resp = sessions[user].get(BASE+APP+f'detail/{i}', timeout=10).json()
        assert resp['code'] != 0 and '无权查看' in resp['msg'],resp
    claim1 = claim(i,'reviewer2')
    before = evidence(i)
    sessions['reviewer2'].get(BASE+APP+f'release/{i}',timeout=10)
    assert evidence(i)==before
    deny('reviewer2',f'release/{i}',{},'操作号')
    deny('reviewer2',f'release/{i}',{'requestId':operation()},'任务已变更')
    deny('reviewer2','reassign',dict(snapshot(claim1),targetId=2),'无权重新分配')
    deny('reviewer2',f'submit-check-form/{i}/1/6',snapshot(claim1),'不允许')
    request('reviewer2',APP+f'release/{i}',data=snapshot(claim1))
    claim2 = claim(i,'reviewer2')
    assert claim1['taskId']==claim2['taskId'] and claim1['version']+2==claim2['version']
    deny('reviewer2',f'release/{i}',snapshot(claim1),'任务已变更')
    data = dict(snapshot(claim2), **{'3':'请补充'})
    request('reviewer2',APP+f'submit-check-form/{i}/1/1',data=data)
    back = current(i,'reviewer','list')
    deny('admin','remove',snapshot(back),'仅申请人')
    deny('admin','edit/2',dict(snapshot(back),formId=1),'仅申请人',files=form())
    deny('reviewer','edit/3',dict(snapshot(back),formId=1),'动作不匹配',files=form())
    request('reviewer',APP+'remove',data=snapshot(back))
    assert evidence(i)[1]=='x'
    print('PASS role/department/applicant, release and reclaim, close and resubmit permissions')

def repeated_node():
    i = submit(3)
    lead = claim(i,'lead')
    path = f'submit-check-form/{i}/1/2'
    old = dict(snapshot(lead), **{'4':'初审'})
    request('lead',APP+path,data=old)
    review(i,'reviewer',1)
    again = claim(i,'lead')
    assert lead['task']==again['task'] and lead['taskId']!=again['taskId']
    before = evidence(i)
    request('lead',APP+path,data=old)
    deny('lead',path,dict(old,requestId=operation(),version=again['version']),'任务已变更')
    assert evidence(i)==before
    first = dict(snapshot(again),**{'4':'复审'})
    results = race(('lead',path,first),('lead',path,dict(first,requestId=operation())))
    assert sum(r['code']==0 for r in results)==1,results
    assert current(i)['assignee']=='checker'
    review(i,'reviewer',2)
    review(i,'operator',5)
    history(i,'021225')
    print('PASS repeated lead node, different keys racing to approve, engine and comments')

def batch():
    a,b = submit(1),submit(1)
    items = [snapshot(current(i)) for i in (a,b)]
    request('reviewer',APP+'claimAll',json=items)
    items = [snapshot(current(i)) for i in (a,b)]
    rejected = call('reviewer2','processAll',json=items)
    assert rejected['code']!=0 and len(rejected['data'])==2,rejected
    for _ in range(2):
        request('reviewer',APP+'processAll',json=items)
    for i in (a,b):
        assert evidence(i) == (3,'c',0,3,2,2,2,0,0)
    print('PASS batch ownership and duplicate approval')

def run():
    for user in ('admin','lead','operator','outside',*CHECKERS):
        rows(user,'listPending')
    permissions()
    competition(10)
    repeated_node()
    batch()
    print('PASS')

if __name__ == '__main__':
    run()
