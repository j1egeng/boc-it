"""Batch D end-to-end verification for execution-returned resubmission re-review policy.

Runs against an isolated local instance (BOCIT_DATA_DIR) with fictional data only.
Verifies all decision-matrix scenarios:
  D-1: Ordinary supplement only -> DIRECT_EXECUTION (opwttask), same process instance, snapshot unchanged.
  D-2: Critical scope/permission/window change -> RE_REVIEW (usertask2), rejected review does NOT update snapshot,
       re-approval updates snapshot to #2.
  D-3: Clearing a previously filled critical field -> RE_REVIEW (CRITICAL_FIELD_CLEARED).
  D-4: Attachment replacement (same filename, different SHA-256) -> RE_REVIEW; unchanged attachment -> DIRECT_EXECUTION.
  D-5: Multi-level it-OPERATION-PLUS (partial lead approval does NOT snapshot; manager approval snapshots;
       repeated returns & consecutive resubmits compare against latest approved snapshot).
  D-6: Form version upgrade (bdap_form.version 1 -> 2) -> fail-closed RE_REVIEW (FORM_VERSION_UPGRADED).
  D-7: Legacy in-flight instance missing snapshot -> fail-closed RE_REVIEW (MISSING_SNAPSHOT).
  D-8: Concurrent resubmit race (2 competing requestIds -> 1 wins, 1 stale rejected), idempotent replay,
       and unauthorized audit endpoint denial.
"""
import argparse
from concurrent.futures import ThreadPoolExecutor
import json
from pathlib import Path
import sys
import requests

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / 'local'))
import run as local_env
from verify_workflow import APP, BASE, current, history, operation, request, sessions, snapshot


def new_session(user):
    s = requests.Session()
    s.trust_env = False
    r = s.post(BASE + 'login', data={'username': user, 'password': 'BocitDemo8!', 'rememberMe': 'false'}, timeout=10)
    assert r.json()['code'] == 0, user
    return s


def claim_any(i, user):
    pending = current(i, user, 'listPending')
    detail_html = request(user, APP + f'detail/{i}')
    assert detail_html and 'refNo' not in detail_html or len(detail_html) > 100
    request(user, APP + f'claim/{i}', data=snapshot(pending))
    return current(i, user, 'listProcessing')


def review(i, user, action):
    row = claim_any(i, user)
    form = request(user, f'bdap/bdapForm/render-check-form/1/{i}')
    section, = form['bdapformSec']
    question, = [q for q in form['bdapformQn'] if q['formSecId'] == section['id']]
    data = snapshot(row)
    data[str(question['id'])] = '测试意见 ' + user
    request(user, APP + f'submit-check-form/{i}/1/{action}', data=data)


def setup_test_fields():
    """Add fictional optional Batch D test questions (upload, permission, window, notes) in this isolated DB."""
    local_env.sql(
        "INSERT IGNORE INTO bdap_form_qn(id,form_id,form_sec_id,title,type,sequence,length,is_required,status,is_amendable) VALUES "
        "(10,1,11,'变更方案附件','upload',10,200,'N','0','Y'),"
        "(11,1,11,'权限范围','text',11,200,'N','0','Y'),"
        "(12,1,11,'执行窗口','text',12,200,'N','0','Y'),"
        "(13,1,11,'补充备注','textarea',13,500,'N','0','Y');"
        "INSERT IGNORE INTO bdap_field_review_rule(biz_id,form_id,form_version,form_qn_id,impact_level,category) VALUES "
        "(0,1,1,10,'CRITICAL','ATTACHMENT'),"
        "(0,1,1,11,'CRITICAL','PERMISSION'),"
        "(0,1,1,12,'CRITICAL','EXEC_WINDOW'),"
        "(0,1,1,13,'SUPPLEMENT','EXPLANATION');",
        'bocit_local',
    )


def submit_rich(biz_id, scope='重启测试服务', reason='初始申请', perm='受控只读', window='02:00~04:00',
                notes='无', attachment=None):
    files = {
        '1': (None, scope),
        '2': (None, reason),
        '11': (None, perm),
        '12': (None, window),
        '13': (None, notes),
    }
    if attachment is not None:
        fname, content = attachment
        files['10'] = (fname, content, 'text/plain')
    return request('admin', APP + 'add', data=dict(bizId=biz_id, formId=1, requestId=operation()), files=files)['data']


def resubmit_rich(app_id, action_code, scope='重启测试服务', reason='补充说明', perm='受控只读',
                  window='02:00~04:00', notes='补充备注', attachment=None, req_id=None):
    row = current(app_id)
    data = dict(snapshot(row), formId=1)
    if req_id:
        data['requestId'] = req_id
    files = {
        '1': (None, scope),
        '2': (None, reason),
        '11': (None, perm),
        '12': (None, window),
        '13': (None, notes),
    }
    if attachment is not None:
        fname, content = attachment
        files['10'] = (fname, content, 'text/plain')
    resp = request('admin', APP + f'edit/{action_code}', data=data, files=files)
    assert resp['data'] == app_id, resp
    return data['requestId']


def audit_view(app_id, user='admin'):
    return request(user, APP + f'rereview-audit/{app_id}')['data']


def case_d1_supplement_only():
    i = submit_rich(2, attachment=('plan.txt', b'plan-v1'))
    exec_id = current(i)['executionId']
    review(i, 'reviewer', 2)
    assert current(i)['task'] == 'opwttask'
    a1 = audit_view(i)
    assert a1['snapshotCount'] == 1 and a1['latestSnapshot']['snapshot_no'] == 1, a1

    review(i, 'operator', 6)
    assert current(i)['status'] == 'rt'
    edit_html = request('admin', APP + f'edit/{i}')
    assert '复审提示' in edit_html and '关键字段' in edit_html, 'Return edit page should display re-review notice'

    # Modify ONLY SUPPLEMENT fields (2, 13) + cosmetic whitespace on CRITICAL field (1), keep attachment unchanged.
    resubmit_rich(i, 3, scope='  重启测试服务 \r\n', reason='仅补充说明内容', notes='额外备注信息', attachment=None)
    after = current(i)
    assert after['status'] == 'p' and after['task'] == 'opwttask' and after['assignee'] == 'opwt_maker', after
    assert after['executionId'] == exec_id, 'Ordinary supplement must NOT start a new workflow instance'
    a2 = audit_view(i)
    assert a2['snapshotCount'] == 1, 'Ordinary supplement must NOT overwrite approved snapshot'
    assert a2['resubmitHistory'][-1]['route_decision'] == 'DIRECT_EXECUTION'
    assert json.loads(a2['resubmitHistory'][-1]['reasons_json']) == ['SUPPLEMENT_ONLY']

    review(i, 'operator', 5)
    assert current(i)['status'] == 'c'
    history(i, '02635')
    print(f'PASS D-1 #{i}: ordinary supplement routed directly to opwttask (same instance, snapshot unchanged)', flush=True)
    return {'app_id': i, 'audit': audit_view(i)}


def case_d2_critical_change_and_reject_preserves_snapshot():
    i = submit_rich(2, perm='只读权限', window='02:00~04:00')
    review(i, 'reviewer', 2)
    assert audit_view(i)['snapshotCount'] == 1
    review(i, 'operator', 6)
    assert current(i)['status'] == 'rt'

    # Client sends edit/3 while modifying CRITICAL permission (11) & window (12) -> server forces RE_REVIEW (usertask2)!
    resubmit_rich(i, 3, perm='生产管理员读写权限', window='10:00~12:00')
    after = current(i)
    assert after['status'] == 'p' and after['task'] == 'usertask2' and after['assignee'] == 'checker', after
    a_rereview = audit_view(i)
    reasons = json.loads(a_rereview['resubmitHistory'][-1]['reasons_json'])
    assert a_rereview['resubmitHistory'][-1]['route_decision'] == 'RE_REVIEW'
    assert reasons == ['CRITICAL_FIELD_CHANGED:11', 'CRITICAL_FIELD_CHANGED:12'], reasons

    # Rejecting re-review must NOT update the approved snapshot (still snapshot #1)!
    review(i, 'reviewer', 1)
    assert current(i)['status'] == 'r'
    assert audit_view(i)['snapshotCount'] == 1, 'Rejected re-review must NOT update approved snapshot'

    # Applicant revises and submits from REJECTED (edit/2) -> reviewer approves -> Snapshot #2 captured!
    resubmit_rich(i, 2, perm='受控读写权限', window='02:00~05:00')
    review(i, 'reviewer', 2)
    assert current(i)['task'] == 'opwttask'
    a_s2 = audit_view(i)
    assert a_s2['snapshotCount'] == 2 and a_s2['latestSnapshot']['snapshot_no'] == 2, a_s2

    review(i, 'operator', 5)
    assert current(i)['status'] == 'c'
    print(f'PASS D-2 #{i}: critical permission/window change forced RE_REVIEW; reject preserved snap #1; re-approve wrote snap #2', flush=True)
    return {'app_id': i, 'audit': audit_view(i)}


def case_d3_clear_critical_field():
    i = submit_rich(2, perm='只读权限')
    review(i, 'reviewer', 2)
    review(i, 'operator', 6)

    # Clearing previously filled CRITICAL field #11 -> must trigger RE_REVIEW (CRITICAL_FIELD_CLEARED:11)!
    resubmit_rich(i, 3, perm='')
    after = current(i)
    assert after['status'] == 'p' and after['task'] == 'usertask2' and after['assignee'] == 'checker', after
    reasons = json.loads(audit_view(i)['resubmitHistory'][-1]['reasons_json'])
    assert reasons == ['CRITICAL_FIELD_CLEARED:11'], reasons

    review(i, 'reviewer', 2)
    assert audit_view(i)['snapshotCount'] == 2
    review(i, 'operator', 5)
    assert current(i)['status'] == 'c'
    print(f'PASS D-3 #{i}: clearing critical field #11 forced RE_REVIEW ({reasons})', flush=True)
    return {'app_id': i, 'audit': audit_view(i)}


def case_d4_attachment_replace_vs_unchanged():
    i = submit_rich(2, attachment=('plan.txt', b'plan-version-1'))
    review(i, 'reviewer', 2)
    review(i, 'operator', 6)

    # Replace attachment with SAME filename but DIFFERENT bytes -> SHA-256 differs -> RE_REVIEW!
    resubmit_rich(i, 3, attachment=('plan.txt', b'plan-version-2-expanded-scope'))
    after = current(i)
    assert after['status'] == 'p' and after['task'] == 'usertask2' and after['assignee'] == 'checker', after
    reasons = json.loads(audit_view(i)['resubmitHistory'][-1]['reasons_json'])
    assert reasons == ['ATTACHMENT_CHANGED:10'], reasons

    # Re-approve -> Snapshot #2 captures both attachment versions.
    review(i, 'reviewer', 2)
    assert audit_view(i)['snapshotCount'] == 2

    # Return a 2nd time -> ordinary supplement WITHOUT uploading new attachment -> DIRECT_EXECUTION!
    review(i, 'operator', 6)
    resubmit_rich(i, 3, reason='二次普通补充，不改附件', attachment=None)
    after2 = current(i)
    assert after2['status'] == 'p' and after2['task'] == 'opwttask' and after2['assignee'] == 'opwt_maker', after2
    assert audit_view(i)['resubmitHistory'][-1]['route_decision'] == 'DIRECT_EXECUTION'

    review(i, 'operator', 5)
    assert current(i)['status'] == 'c'
    print(f'PASS D-4 #{i}: same-name attachment content replacement triggered RE_REVIEW; unchanged attachment went DIRECT_EXECUTION', flush=True)
    return {'app_id': i, 'audit': audit_view(i)}


def case_d5_multilevel_repeated_returns():
    # it-OPERATION-PLUS (bizId=3): lead (usertask2) -> reviewer (usertask3) -> operator (opwttask)
    i = submit_rich(3, scope='多级测试变更V1')
    review(i, 'lead', 2)
    assert current(i)['task'] == 'usertask3'
    assert audit_view(i)['snapshotCount'] == 0, 'Partial lead approval must NOT capture final approval snapshot'

    review(i, 'reviewer', 2)
    assert current(i)['task'] == 'opwttask'
    assert audit_view(i)['snapshotCount'] == 1, 'Manager approval entering opwttask must capture Snapshot #1'

    # Return #1 -> ordinary supplement -> DIRECT_EXECUTION (still Snapshot #1)
    review(i, 'operator', 6)
    resubmit_rich(i, 3, scope='多级测试变更V1', reason='多级普通补充1')
    assert current(i)['task'] == 'opwttask' and audit_view(i)['snapshotCount'] == 1

    # Return #2 -> critical scope change -> RE_REVIEW back to lead (usertask2), then manager (usertask3) -> Snapshot #2!
    review(i, 'operator', 6)
    resubmit_rich(i, 3, scope='多级测试变更V2-扩大范围', reason='扩大变更对象')
    assert current(i)['task'] == 'usertask2' and current(i)['assignee'] == 'lead'
    review(i, 'lead', 2)
    assert current(i)['task'] == 'usertask3' and audit_view(i)['snapshotCount'] == 1
    review(i, 'reviewer', 2)
    assert current(i)['task'] == 'opwttask' and audit_view(i)['snapshotCount'] == 2

    # Return #3 -> ordinary supplement matching Snapshot #2 ("多级测试变更V2-扩大范围") -> DIRECT_EXECUTION!
    review(i, 'operator', 6)
    resubmit_rich(i, 3, scope='多级测试变更V2-扩大范围', reason='基于快照2的普通补充')
    assert current(i)['task'] == 'opwttask'
    assert audit_view(i)['resubmitHistory'][-1]['route_decision'] == 'DIRECT_EXECUTION'
    assert audit_view(i)['resubmitHistory'][-1]['snapshot_no'] == 2

    review(i, 'operator', 5)
    assert current(i)['status'] == 'c'
    print(f'PASS D-5 #{i}: multi-level it-OPERATION-PLUS repeated returns & snapshot #1 -> #2 progression verified', flush=True)
    return {'app_id': i, 'audit': audit_view(i)}


def case_d6_form_version_upgrade():
    i = submit_rich(2)
    review(i, 'reviewer', 2)
    review(i, 'operator', 6)
    assert audit_view(i)['latestSnapshot']['form_version'] == 1

    try:
        local_env.sql(
            "UPDATE bdap_form SET version=2 WHERE id=1;"
            "INSERT IGNORE INTO bdap_field_review_rule(biz_id,form_id,form_version,form_qn_id,impact_level,category) "
            "SELECT biz_id, form_id, 2, form_qn_id, impact_level, category FROM bdap_field_review_rule WHERE form_id=1 AND form_version=1;",
            'bocit_local',
        )
        # Even ordinary supplement must fail-closed into RE_REVIEW when form version upgraded!
        resubmit_rich(i, 3, reason='表单升级后的普通补充')
        after = current(i)
        assert after['status'] == 'p' and after['task'] == 'usertask2' and after['assignee'] == 'checker', after
        reasons = json.loads(audit_view(i)['resubmitHistory'][-1]['reasons_json'])
        assert reasons == ['FORM_VERSION_UPGRADED:1->2'], reasons

        review(i, 'reviewer', 2)
        assert audit_view(i)['latestSnapshot']['form_version'] == 2
        review(i, 'operator', 5)
        assert current(i)['status'] == 'c'
    finally:
        local_env.sql("UPDATE bdap_form SET version=1 WHERE id=1", 'bocit_local')
    print(f'PASS D-6 #{i}: form version upgrade 1->2 failed closed into RE_REVIEW and captured v2 snapshot', flush=True)
    return {'app_id': i, 'audit': audit_view(i)}


def case_d7_missing_snapshot_legacy_compat():
    i = submit_rich(2)
    review(i, 'reviewer', 2)
    review(i, 'operator', 6)
    # Simulate a legacy in-flight application that entered RETURNED before Batch D existed (no snapshot row).
    local_env.sql(f"DELETE FROM bdap_approved_snapshot WHERE app_id={i}", 'bocit_local')
    assert audit_view(i)['latestSnapshot'] is None

    resubmit_rich(i, 3, reason='旧在途单普通补充')
    after = current(i)
    assert after['status'] == 'p' and after['task'] == 'usertask2' and after['assignee'] == 'checker', after
    reasons = json.loads(audit_view(i)['resubmitHistory'][-1]['reasons_json'])
    assert reasons == ['MISSING_SNAPSHOT'], reasons

    # Once re-approved, Snapshot #1 is created and subsequent ordinary supplements go straight to execution.
    review(i, 'reviewer', 2)
    assert audit_view(i)['snapshotCount'] == 1
    review(i, 'operator', 6)
    resubmit_rich(i, 3, reason='补齐快照后的普通补充')
    assert current(i)['task'] == 'opwttask'
    review(i, 'operator', 5)
    assert current(i)['status'] == 'c'
    print(f'PASS D-7 #{i}: missing legacy snapshot failed closed (MISSING_SNAPSHOT) and recovered after re-approval', flush=True)
    return {'app_id': i, 'audit': audit_view(i)}


def case_d8_concurrent_edit_and_security():
    i = submit_rich(2, scope='并发基准')
    review(i, 'reviewer', 2)
    review(i, 'operator', 6)

    # Unauthorized user outside ITD must NOT read rereview-audit (GET endpoint).
    denied_resp = sessions['outside'].get(
        BASE + APP + f'rereview-audit/{i}',
        headers={'X-Requested-With': 'XMLHttpRequest'},
        timeout=20,
    )
    if 'json' in denied_resp.headers.get('Content-Type', ''):
        denied_body = denied_resp.json()
        assert denied_body.get('code', 0) != 0, denied_body
    else:
        assert denied_resp.status_code != 200 or 'latestSnapshot' not in denied_resp.text, denied_resp.text[:200]

    base_row = current(i)
    snap_a = dict(snapshot(base_row), formId=1)
    snap_b = dict(snapshot(base_row), formId=1)

    sess_a, sess_b = new_session('admin'), new_session('admin')

    def fire(sess, data, scope):
        files = {'1': (None, scope), '2': (None, '并发重提'), '11': (None, '受控只读'), '12': (None, '02:00~04:00'), '13': (None, '无')}
        r = sess.post(BASE + APP + 'edit/3', data=data, files=files, timeout=20)
        return r.json()

    with ThreadPoolExecutor(max_workers=2) as pool:
        fa = pool.submit(fire, sess_a, snap_a, '并发基准')              # ordinary supplement
        fb = pool.submit(fire, sess_b, snap_b, '并发修改关键范围')       # critical change
        ra, rb = fa.result(), fb.result()

    wins = [(r, d, sc) for r, d, sc in [(ra, snap_a, '并发基准'), (rb, snap_b, '并发修改关键范围')] if r.get('code') == 0]
    losses = [r for r in (ra, rb) if r.get('code') != 0]
    assert len(wins) == 1 and len(losses) == 1, (ra, rb)

    win_resp, win_data, win_scope = wins[0]
    # Idempotent replay of the exact winning requestId must return the same app_id without duplicate effect.
    replay = fire(sess_a, win_data, win_scope)
    assert replay.get('code') == 0 and replay.get('data') == i, replay

    # Confirm actual workflow node matches winning resubmit audit decision!
    aud = audit_view(i)
    assert len(aud['resubmitHistory']) == 1, aud
    route = aud['resubmitHistory'][0]['route_decision']
    live = current(i)
    if route == 'RE_REVIEW':
        assert live['task'] == 'usertask2' and live['assignee'] == 'checker', live
        review(i, 'reviewer', 2)
    else:
        assert live['task'] == 'opwttask' and live['assignee'] == 'opwt_maker', live
    review(i, 'operator', 5)
    assert current(i)['status'] == 'c'
    print(f'PASS D-8 #{i}: concurrent resubmit 1-win/1-reject (winner={route}), idempotent replay safe, unauthorized audit denied', flush=True)
    return {'app_id': i, 'winner_route': route, 'audit': audit_view(i)}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--out', default=str(ROOT / 'docs/approval/round2/d/rereview-results.json'))
    args = parser.parse_args()

    # Pre-warm sessions for all roles used in Batch D.
    for u in ('admin', 'reviewer', 'lead', 'operator', 'outside'):
        request(u, APP + 'listPending', data={'pageNum': 1, 'pageSize': 1})

    setup_test_fields()
    report = {
        'D1_supplement_only': case_d1_supplement_only(),
        'D2_critical_change_and_reject': case_d2_critical_change_and_reject_preserves_snapshot(),
        'D3_clear_critical_field': case_d3_clear_critical_field(),
        'D4_attachment_replace_vs_unchanged': case_d4_attachment_replace_vs_unchanged(),
        'D5_multilevel_repeated_returns': case_d5_multilevel_repeated_returns(),
        'D6_form_version_upgrade': case_d6_form_version_upgrade(),
        'D7_missing_snapshot_legacy': case_d7_missing_snapshot_legacy_compat(),
        'D8_concurrent_edit_and_security': case_d8_concurrent_edit_and_security(),
    }

    out_path = Path(args.out)
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_text(json.dumps(report, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    print('PASS verify_rereview all 8 scenarios ->', out_path, flush=True)


if __name__ == '__main__':
    main()
