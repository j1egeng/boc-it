"""Integration scenarios against the running loopback demo. Creates fictional requests."""
import sys
import uuid
import requests

BASE = 'http://127.0.0.1:8082/it/'
APP = 'bdap/bdapApp/'
sessions = {}

def request(user, path, **options):
    if user not in sessions:
        s = sessions[user] = requests.Session()
        s.trust_env = False
        r = s.post(BASE+'login', data={'username': user, 'password': 'BocitDemo8!', 'rememberMe': 'false'}, timeout=10)
        assert r.json()['code'] == 0, user
    s = sessions[user]
    r = s.request('POST' if options else 'GET', BASE+path, timeout=20, **options)
    r.raise_for_status()
    if 'json' in r.headers.get('Content-Type',''):
        body = r.json()
        if isinstance(body,dict):
            assert body.get('code',0)==0, (path,str(body)[:200])
        return body
    return r.text

def rows(user, name):
    return request(user, APP+name, data={'pageSize': 200, 'pageNum': 1})['rows']

def verify(i, status, role=None):
    row = current(i)
    assert row['status']==status and row.get('assignee')==role, (i,row['status'],row.get('assignee'))
    png = sessions['admin'].get(BASE+APP+'workflow-diagram/'+row['executionId'],timeout=10)
    assert png.content.startswith(b'\x89PNG'), i
    print('Application',i,'status',status,'role',role,flush=True)

def operation():
    return str(uuid.uuid4())

def snapshot(row):
    return dict(appId=row['id'], taskId=row['taskId'], version=row['version'], requestId=operation())

def current(i, user='admin', name='list'):
    if name=='list':
        row, = request(user, APP+name, data={'id':i, 'pageNum':1, 'pageSize':1})['rows']
        assert row['id']==i
        return row
    return next(r for r in rows(user,name) if r['id']==i)

def form(reason='测试申请'):
    return {'1':(None,'本地流程验收'),'2':(None,reason)}

def submit(model, user='admin', key=None):
    return request(user, APP+'add', data=dict(bizId=model,formId=1,requestId=key or operation()),
                   files=form())['data']

def claim(i,user):
    pending = current(i,user,'listPending')
    assert '本地流程验收' in request(user,APP+f'detail/{i}')
    request(user,APP+f'claim/{i}',data=snapshot(pending))
    return current(i,user,'listProcessing')

def review(i,user,action):
    row = claim(i,user)
    form = request(user,f'bdap/bdapForm/render-check-form/1/{i}')
    section, = form['bdapformSec']
    question, = [q for q in form['bdapformQn'] if q['formSecId']==section['id']]
    data = snapshot(row)
    data[str(question['id'])]='测试意见 '+user
    request(user,APP+f'submit-check-form/{i}/1/{action}',data=data)

def resubmit(i,action):
    assert '测试意见' in request('admin',APP+f'edit/{i}')
    data = dict(snapshot(current(i)),formId=1)
    assert request('admin',APP+f'edit/{action}',data=data,files=form('补充说明'))['data']==i

def history(i,expected):
    actual = [a['actionType'] for a in request('admin',APP+f'list-comment/{i}')]
    assert actual==list(expected), actual
    print('Action history:',actual)

def run():
    i=submit(1)
    review(i,'reviewer',1)
    verify(i,'r','developer')
    resubmit(i,2)
    review(i,'reviewer',2)
    verify(i,'c')
    history(i,'0132')
    i=submit(1)
    review(i,'reviewer',1)
    request('admin',APP+'remove',data=snapshot(current(i)))
    verify(i,'x')
    i=submit(2)
    review(i,'reviewer',2)
    verify(i,'p','opwt_maker')
    review(i,'operator',6)
    verify(i,'rt','developer')
    resubmit(i,3)
    verify(i,'p','opwt_maker')
    review(i,'operator',5)
    verify(i,'c')
    history(i,'02635')
    i=submit(3)
    review(i,'lead',1)
    verify(i,'r','developer')
    resubmit(i,2)
    review(i,'lead',2)
    verify(i,'p','checker')
    review(i,'reviewer',1)
    verify(i,'p','lead')
    if '--pause' in sys.argv:
        print('After restart run python local/verify_workflow.py --resume',i)
    else:
        finish(i)

def finish(i):
    review(i,'lead',2)
    review(i,'reviewer',2)
    review(i,'operator',5)
    verify(i,'c')
    history(i,'01321225')
    print('PASS')

if __name__=='__main__':
    if '--resume' in sys.argv:
        finish(int(sys.argv[-1]))
    else:
        run()
