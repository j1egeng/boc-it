"""Phase 4 acceptance against the local demo only. Creates four fictional applications."""
from verify_workflow import APP, request, rows, submit, claim, current, snapshot, history, review, form
from verify_approval import call, deny, evidence


def detail(user, row, *, approval=False, execution=False):
    html = request(user, APP + 'detail/' + str(row['id']))
    assert ('id="accept"' in html) == approval
    assert ('id="reject"' in html) == approval
    assert ('id="finish"' in html) == execution
    assert ('id="amend"' in html) == execution


def transfer():
    i = submit(1)
    detail('dispatcher', current(i))
    row = claim(i, 'dispatcher')
    detail('dispatcher', row, approval=True)
    assert row['params']['canTransfer'] and row['params']['canApprove']
    assert 'Local Reviewer' in request('dispatcher', APP + f'reassign/{i}')
    before = evidence(i)
    for target in (46, 44, 41, 1):
        deny('dispatcher', 'reassign', dict(snapshot(row), targetId=target), '接收人')
    for code in (0, 3, 4, 5, 6, 7):
        deny('dispatcher', f'submit-check-form/{i}/1/{code}', snapshot(row), '不允许')
    deny('dispatcher', f'submit-check-form/{i}/1/1', snapshot(row), '退回原因')
    assert evidence(i) == before
    data = dict(snapshot(row), targetId=2)
    for _ in range(2):
        request('dispatcher', APP + 'reassign', data=data)
    moved = current(i, 'reviewer', 'listProcessing')
    assert moved['taskId'] == row['taskId'] and moved['version'] == row['version'] + 1
    assert moved['ownerId'] == 2 and not moved['params']['canTransfer']
    assert evidence(i) == (3, 'p', 2, 3, 2, 2, 2, 1, 1)
    detail('dispatcher', moved)
    deny('dispatcher', f'submit-check-form/{i}/1/2', snapshot(moved), '领取人')
    request('reviewer', APP + f'submit-check-form/{i}/1/2', data=snapshot(moved))
    history(i, '042')
    assert evidence(i) == (4, 'c', 0, 4, 3, 2, 2, 0, 0)
    print(f'PASS #{i} transfer once, task ID unchanged, old owner blocked, new owner approved')


def mixed_batch():
    a, b = submit(1), submit(1)
    first = claim(a, 'reviewer')
    second = claim(b, 'reviewer2')
    good, other = snapshot(first), snapshot(second)
    before = evidence(b)
    duplicate = call('reviewer', 'processAll', json=[good, good])
    assert duplicate['code'] != 0 and '重复' in duplicate['msg']
    assert evidence(a)[1] == 'p'
    for _ in range(2):
        result = call('reviewer', 'processAll', json=[other, good])
        assert result['code'] != 0 and list(result['data']) == [str(b)], result
        assert evidence(b) == before
        assert evidence(a) == (3, 'c', 0, 3, 2, 2, 2, 0, 0)
    request('reviewer2', APP + f'submit-check-form/{b}/1/2', data=snapshot(second))
    assert evidence(a) == evidence(b)
    history(a, '02')
    history(b, '02')
    print(f'PASS #{a}, #{b} mixed batch isolated failures, replay safe, same outcome as single approval')


def execution():
    i = submit(2)
    review(i, 'reviewer', 2)
    row = claim(i, 'operator')
    assert not row['params']['canApprove']
    detail('operator', row, execution=True)
    before = evidence(i)
    for code in (1, 2, 4):
        deny('operator', f'submit-check-form/{i}/1/{code}', snapshot(row), '不允许')
    deny('operator', f'submit-check-form/{i}/1/6', snapshot(row), '退回原因')
    bad = call('operator', 'processAll', json=[snapshot(row)])
    assert bad['code'] != 0 and '不允许' in bad['data'][str(i)], bad
    assert evidence(i) == before
    request('operator', APP + f'submit-check-form/{i}/1/6', data={**snapshot(row), '6':'需要补充'})
    returned = current(i)
    assert returned['status'] == 'rt' and returned['task'] == 'usertask1'
    assert 'resubmitCode = 3' in request('admin', APP + f'edit/{i}')
    deny('admin', 'edit/2', dict(snapshot(returned), formId=1), '动作不匹配', files=form())
    request('admin', APP + 'remove', data=snapshot(returned))
    assert evidence(i)[1] == 'x' and evidence(i)[-2:] == (0, 0)
    detail('admin', current(i))
    print(f'PASS #{i} execution rejects approval, return needs reason, applicant may close')


def run():
    for user in ('admin', 'reviewer', 'reviewer2', 'operator', 'dispatcher'):
        rows(user, 'listPending')
    transfer()
    mixed_batch()
    execution()
    print('PASS')


if __name__ == '__main__':
    run()
