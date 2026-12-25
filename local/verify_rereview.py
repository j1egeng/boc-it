"""Batch D end-to-end verification for execution-returned resubmission re-review policy.

Runs against an isolated local instance (BOCIT_DATA_DIR) with fictional data only.
Modes:
  --mode enabled  (default, server started with --rereview-enabled=true):
    D-1:  Ordinary supplement only -> DIRECT_EXECUTION (opwttask), same process instance, snapshot unchanged, accurate UI notice.
    D-2:  Critical permission/window change -> RE_REVIEW (usertask2), reject preserves snap #1, re-approve writes snap #2.
    D-3a: Explicit clear of critical field #11 -> persisted empty in DB & detail view BEFORE re-approval, snap #1 preserved,
          snap #2 stores empty "", subsequent restore back to old value MUST trigger RE_REVIEW (CRITICAL_FIELD_CHANGED:11).
    D-3b: Explicit clear semantics: omitted field preserved, SUPPLEMENT field clear persisted & direct, required field clear rejected.
    D-4:  Attachment replacement with SAME filename & EXACT SAME byte size (different SHA-256) -> RE_REVIEW; unchanged -> DIRECT_EXECUTION.
    D-5:  Multi-level it-OPERATION-PLUS (partial lead approval does NOT snapshot; final approval snapshots; repeated returns).
    D-6:  Form version upgrade (bdap_form.version 1 -> 2) -> fail-closed RE_REVIEW (FORM_VERSION_UPGRADED).
    D-7:  Legacy in-flight instance missing snapshot -> fail-closed RE_REVIEW (MISSING_SNAPSHOT) & recovery.
    D-8:  Concurrent resubmit race (2 competing requestIds -> 1 win / 1 reject), idempotent replay, unauthorized GET audit denied.
    D-9:  Real disk attachment unavailability suite:
          - D-9a: Missing BEFORE initial approval -> blocked BEFORE engine advancement (0 recovery/snapshot), passes after restore.
          - D-9b: Missing AFTER approval -> RE_REVIEW (ATTACHMENT_MISSING:10), approve while still missing blocked BEFORE engine,
                  passes after restore -> verified snap #2 -> subsequent ordinary supplement goes DIRECT_EXECUTION.
          - D-9c: READ_ERROR (file path replaced by directory) -> ATTACHMENT_READ_ERROR:10, approve blocked, passes after restore.
          - D-9d: Legacy pre-rework placeholder snapshot (status=null) -> still missing fails closed; restored triggers re-review.
    D-10: Business-specific rule override (bizId=2 overrides form default) & unclassified field change (UNCLASSIFIED_FIELD_CHANGED).
  --mode disabled (server started with default bocit.approval.rereview.enabled=false):
    D-11: Disabled default preserves pre-D direct routing, writes 0 snapshots/audits, edit page hides re-review notice.
  --mode recovery (server started with --recovery-test --rereview-enabled=true):
    D-12a: Double lost reply (timeout on critical RESUBMIT + timeout on RE_REVIEW approve) -> HISTORY_REPAIRED, single write each.
    D-12b: Critical attachment vanishes AFTER prepare/engine delivery and BEFORE commit -> RETRY_LOCAL_COMMIT (no fake snapshot),
           restoring file completes DONE (HISTORY_REPAIRED) with verified snapshot and single engine execution.
"""
import argparse
from concurrent.futures import ThreadPoolExecutor
import hashlib
import json
from pathlib import Path
import sys
import time
import requests

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / 'local'))
import run as local_env
from verify_workflow import APP, BASE, current, history, operation, request, sessions, snapshot


def db(q):
    return local_env.sql(q, 'bocit_local')


def new_session(user):
    s = requests.Session()
    s.trust_env = False
    r = s.post(BASE + 'login', data={'username': user, 'password': 'BocitDemo8!', 'rememberMe': 'false'}, timeout=10)
    assert r.json()['code'] == 0, user
    return s


def post_raw(user, path, data=None, files=None):
    s = sessions[user]
    r = s.post(BASE + APP + path, data=data or {}, files=files,
               headers={'X-Requested-With': 'XMLHttpRequest'}, timeout=20)
    return r.status_code, r.json() if 'json' in r.headers.get('Content-Type', '') else {'raw': r.text[:200]}


def claim_any(i, user):
    pending = current(i, user, 'listPending')
    detail_html = request(user, APP + f'detail/{i}')
    assert detail_html and len(detail_html) > 100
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


def try_approve_claimed(i, user, row):
    form = request(user, f'bdap/bdapForm/render-check-form/1/{i}')
    section, = form['bdapformSec']
    question, = [q for q in form['bdapformQn'] if q['formSecId'] == section['id']]
    data = snapshot(row)
    data[str(question['id'])] = '尝试审批 ' + user
    status, body = post_raw(user, f'submit-check-form/{i}/1/2', data=data)
    return data['requestId'], status, body


def setup_test_fields():
    """Add fictional optional Batch D test questions (upload, permission, window, notes) in this isolated DB."""
    db(
        "INSERT IGNORE INTO bdap_form_qn(id,form_id,form_sec_id,title,type,sequence,length,is_required,status,is_amendable) VALUES "
        "(10,1,11,'变更方案附件','upload',10,200,'N','0','Y'),"
        "(11,1,11,'权限范围','text',11,200,'N','0','Y'),"
        "(12,1,11,'执行窗口','text',12,200,'N','0','Y'),"
        "(13,1,11,'补充备注','textarea',13,500,'N','0','Y');"
        "INSERT IGNORE INTO bdap_field_review_rule(biz_id,form_id,form_version,form_qn_id,impact_level,category) VALUES "
        "(0,1,1,10,'CRITICAL','ATTACHMENT'),"
        "(0,1,1,11,'CRITICAL','PERMISSION'),"
        "(0,1,1,12,'CRITICAL','EXEC_WINDOW'),"
        "(0,1,1,13,'SUPPLEMENT','EXPLANATION');"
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
                  window='02:00~04:00', notes='补充备注', attachment=None, req_id=None, omit_fields=()):
    row = current(app_id)
    data = dict(snapshot(row), formId=1)
    if req_id:
        data['requestId'] = req_id
    raw_fields = {
        '1': scope,
        '2': reason,
        '11': perm,
        '12': window,
        '13': notes,
    }
    files = {k: (None, v) for k, v in raw_fields.items() if k not in omit_fields}
    if attachment is not None:
        fname, content = attachment
        files['10'] = (fname, content, 'text/plain')
    resp = request('admin', APP + f'edit/{action_code}', data=data, files=files)
    assert resp['data'] == app_id, resp
    return data['requestId']


def audit_view(app_id, user='admin'):
    return request(user, APP + f'rereview-audit/{app_id}')['data']


def latest_snapshot_json(app_id):
    raw = db(
        f"SELECT snapshot_no, answers_json, attachments_json FROM bdap_approved_snapshot "
        f"WHERE app_id={app_id} ORDER BY snapshot_no DESC LIMIT 1"
    )
    assert raw, f"No snapshot found for app {app_id}"
    no_str, ans_raw, att_raw = raw.split('\t', 2)
    return int(no_str), json.loads(ans_raw), json.loads(att_raw)


def stored_ans(app_id, qn_id):
    return db(f"SELECT CONCAT('[', COALESCE(ans_value, ''), ']') FROM bdap_form_qn_ans WHERE app_id={app_id} AND form_qn_id={qn_id}")


def case_d1_supplement_only():
    i = submit_rich(2, attachment=('plan.txt', b'plan-v1'))
    exec_id = current(i)['executionId']
    review(i, 'reviewer', 2)
    assert current(i)['task'] == 'opwttask'
    a1 = audit_view(i)
    assert a1['enabled'] is True and a1['snapshotCount'] == 1 and a1['latestSnapshot']['snapshot_no'] == 1, a1

    review(i, 'operator', 6)
    assert current(i)['status'] == 'rt'
    edit_html = request('admin', APP + f'edit/{i}')
    assert '复审提示' in edit_html and '审批快照' in edit_html and '关键附件' in edit_html, edit_html[:400]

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

    resubmit_rich(i, 3, perm='生产管理员读写权限', window='10:00~12:00')
    after = current(i)
    assert after['status'] == 'p' and after['task'] == 'usertask2' and after['assignee'] == 'checker', after
    a_rereview = audit_view(i)
    reasons = json.loads(a_rereview['resubmitHistory'][-1]['reasons_json'])
    assert a_rereview['resubmitHistory'][-1]['route_decision'] == 'RE_REVIEW'
    assert reasons == ['CRITICAL_FIELD_CHANGED:11', 'CRITICAL_FIELD_CHANGED:12'], reasons

    review(i, 'reviewer', 1)
    assert current(i)['status'] == 'r'
    assert audit_view(i)['snapshotCount'] == 1, 'Rejected re-review must NOT update approved snapshot'

    resubmit_rich(i, 2, perm='受控读写权限', window='02:00~05:00')
    review(i, 'reviewer', 2)
    assert current(i)['task'] == 'opwttask'
    a_s2 = audit_view(i)
    assert a_s2['snapshotCount'] == 2 and a_s2['latestSnapshot']['snapshot_no'] == 2, a_s2

    review(i, 'operator', 5)
    assert current(i)['status'] == 'c'
    print(f'PASS D-2 #{i}: critical permission/window change forced RE_REVIEW; reject preserved snap #1; re-approve wrote snap #2', flush=True)
    return {'app_id': i, 'audit': audit_view(i)}


def case_d3_clear_critical_field_and_restore():
    """Value-level verification: explicit empty string persists in DB & detail view, updates snap #2 to "",
    preserves snap #1 unchanged, and restoring old value on next return MUST trigger RE_REVIEW."""
    i = submit_rich(2, perm='只读权限')
    review(i, 'reviewer', 2)
    assert stored_ans(i, 11) == '[只读权限]'
    s1_no, s1_ans, _ = latest_snapshot_json(i)
    assert s1_no == 1 and s1_ans['11'] == '只读权限', (s1_no, s1_ans)

    review(i, 'operator', 6)
    resubmit_rich(i, 3, perm='')
    after = current(i)
    assert after['status'] == 'p' and after['task'] == 'usertask2' and after['assignee'] == 'checker', after
    reasons = json.loads(audit_view(i)['resubmitHistory'][-1]['reasons_json'])
    assert reasons == ['CRITICAL_FIELD_CLEARED:11'], reasons

    # Value-level checks BEFORE re-approval: DB answer & reviewer detail view must already be empty!
    assert stored_ans(i, 11) == '[]', f"Cleared field 11 was NOT persisted empty: {stored_ans(i, 11)}"
    detail_html = request('reviewer', APP + f'detail/{i}')
    assert '只读权限' not in detail_html, 'Reviewer detail view still shows old cleared permission value'

    # Re-approve -> Snapshot #2 must record empty "" while Snapshot #1 retains '只读权限'.
    review(i, 'reviewer', 2)
    assert audit_view(i)['snapshotCount'] == 2
    s2_no, s2_ans, _ = latest_snapshot_json(i)
    assert s2_no == 2 and s2_ans.get('11') == '', (s2_no, s2_ans)
    snap1_val = db(f"SELECT JSON_UNQUOTE(JSON_EXTRACT(answers_json, '$.\"11\"')) FROM bdap_approved_snapshot WHERE app_id={i} AND snapshot_no=1")
    assert snap1_val == '只读权限', snap1_val

    # Second return: restoring '只读权限' from empty Snapshot #2 MUST trigger RE_REVIEW!
    review(i, 'operator', 6)
    resubmit_rich(i, 3, perm='只读权限')
    after_restore = current(i)
    assert after_restore['task'] == 'usertask2' and after_restore['assignee'] == 'checker', after_restore
    restore_reasons = json.loads(audit_view(i)['resubmitHistory'][-1]['reasons_json'])
    assert restore_reasons == ['CRITICAL_FIELD_CHANGED:11'], restore_reasons
    assert stored_ans(i, 11) == '[只读权限]'

    review(i, 'reviewer', 2)
    s3_no, s3_ans, _ = latest_snapshot_json(i)
    assert s3_no == 3 and s3_ans.get('11') == '只读权限', (s3_no, s3_ans)
    review(i, 'operator', 5)
    assert current(i)['status'] == 'c'
    print(f'PASS D-3a #{i}: explicit clear persisted [] before review, snap #1 preserved, snap #2="", restore triggered RE_REVIEW -> snap #3', flush=True)
    return {'app_id': i, 'audit': audit_view(i), 'snap2_11': s2_ans.get('11'), 'snap3_11': s3_ans.get('11')}


def case_d3b_clear_edge_semantics():
    """Verify omitted field preserved, SUPPLEMENT field explicit clear persisted & direct, and required field clear rejected."""
    i = submit_rich(2, scope='核心变更项', perm='保留权限', notes='原补充备注')
    review(i, 'reviewer', 2)
    review(i, 'operator', 6)

    # 1. Required field #1 sent as empty or whitespace -> MUST be rejected with zero side effects.
    row = current(i)
    bad_data = dict(snapshot(row), formId=1)
    bad_files = {'1': (None, '   '), '2': (None, '补充说明'), '11': (None, '保留权限')}
    _, bad_body = post_raw('admin', 'edit/3', data=bad_data, files=bad_files)
    assert bad_body.get('code', 0) != 0 and '必填' in bad_body.get('msg', ''), bad_body
    assert current(i)['status'] == 'rt' and stored_ans(i, 1) == '[核心变更项]'

    # 2. Omit field #11 (must NOT clear DB), explicitly clear SUPPLEMENT field #13='' (MUST persist empty),
    #    and normalize whitespace on #1 -> DIRECT_EXECUTION!
    resubmit_rich(i, 3, scope='  核心变更项 \r\n', reason='仅清空备注', notes='', omit_fields=('11',))
    after = current(i)
    assert after['task'] == 'opwttask' and after['assignee'] == 'opwt_maker', after
    assert stored_ans(i, 11) == '[保留权限]', f"Omitted field 11 was accidentally cleared: {stored_ans(i, 11)}"
    assert stored_ans(i, 13) == '[]', f"Explicitly cleared supplement field 13 not persisted empty: {stored_ans(i, 13)}"
    assert json.loads(audit_view(i)['resubmitHistory'][-1]['reasons_json']) == ['SUPPLEMENT_ONLY']

    review(i, 'operator', 5)
    assert current(i)['status'] == 'c'
    print(f'PASS D-3b #{i}: omitted field preserved, supplement clear persisted empty & direct, required clear rejected', flush=True)
    return {'app_id': i, 'perm_11': stored_ans(i, 11), 'notes_13': stored_ans(i, 13)}


def case_d4_attachment_same_size_replace_vs_unchanged():
    p1 = b'plan-ver-1-AAAA'  # 15 bytes
    p2 = b'plan-ver-2-BBBB'  # exact same 15 bytes, different SHA-256!
    assert len(p1) == len(p2)
    h1 = hashlib.sha256(p1).hexdigest()
    h2 = hashlib.sha256(p2).hexdigest()

    i = submit_rich(2, attachment=('plan.txt', p1))
    review(i, 'reviewer', 2)
    s1_no, _, s1_att = latest_snapshot_json(i)
    assert s1_no == 1 and s1_att['10'] == [{'name': 'plan.txt', 'size': 15, 'sha256': h1, 'status': 'VERIFIED'}], s1_att

    review(i, 'operator', 6)
    # Replace with SAME filename AND EXACT SAME byte size, different content -> MUST trigger RE_REVIEW!
    resubmit_rich(i, 3, attachment=('plan.txt', p2))
    after = current(i)
    assert after['status'] == 'p' and after['task'] == 'usertask2' and after['assignee'] == 'checker', after
    reasons = json.loads(audit_view(i)['resubmitHistory'][-1]['reasons_json'])
    assert reasons == ['ATTACHMENT_CHANGED:10'], reasons

    review(i, 'reviewer', 2)
    s2_no, _, s2_att = latest_snapshot_json(i)
    assert s2_no == 2 and s2_att['10'] == [{'name': 'plan.txt', 'size': 15, 'sha256': h2, 'status': 'VERIFIED'}], s2_att
    assert db(f"SELECT COUNT(*) FROM bdap_attachment WHERE app_id={i}") == '2', 'Both attachment rows must remain for audit history'

    # Second return -> ordinary supplement WITHOUT uploading new attachment -> DIRECT_EXECUTION!
    review(i, 'operator', 6)
    resubmit_rich(i, 3, reason='二次普通补充，不改附件', attachment=None)
    after2 = current(i)
    assert after2['status'] == 'p' and after2['task'] == 'opwttask' and after2['assignee'] == 'opwt_maker', after2
    assert audit_view(i)['resubmitHistory'][-1]['route_decision'] == 'DIRECT_EXECUTION'

    review(i, 'operator', 5)
    assert current(i)['status'] == 'c'
    print(f'PASS D-4 #{i}: same-name same-size different-content attachment triggered RE_REVIEW with real SHA-256; unchanged went DIRECT_EXECUTION', flush=True)
    return {'app_id': i, 'audit': audit_view(i), 'sha256_v1': h1, 'sha256_v2': h2}


def case_d5_multilevel_repeated_returns():
    i = submit_rich(3, scope='多级测试变更V1')
    review(i, 'lead', 2)
    assert current(i)['task'] == 'usertask3'
    assert audit_view(i)['snapshotCount'] == 0, 'Partial lead approval must NOT capture final approval snapshot'

    review(i, 'reviewer', 2)
    assert current(i)['task'] == 'opwttask'
    assert audit_view(i)['snapshotCount'] == 1

    review(i, 'operator', 6)
    resubmit_rich(i, 3, scope='多级测试变更V1', reason='多级普通补充1')
    assert current(i)['task'] == 'opwttask' and audit_view(i)['snapshotCount'] == 1

    review(i, 'operator', 6)
    resubmit_rich(i, 3, scope='多级测试变更V2-扩大范围', reason='扩大变更对象')
    assert current(i)['task'] == 'usertask2' and current(i)['assignee'] == 'lead'
    review(i, 'lead', 2)
    assert current(i)['task'] == 'usertask3' and audit_view(i)['snapshotCount'] == 1
    review(i, 'reviewer', 2)
    assert current(i)['task'] == 'opwttask' and audit_view(i)['snapshotCount'] == 2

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
        db(
            "UPDATE bdap_form SET version=2 WHERE id=1;"
            "INSERT IGNORE INTO bdap_field_review_rule(biz_id,form_id,form_version,form_qn_id,impact_level,category) "
            "SELECT biz_id, form_id, 2, form_qn_id, impact_level, category FROM bdap_field_review_rule WHERE form_id=1 AND form_version=1;"
        )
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
        db("UPDATE bdap_form SET version=1 WHERE id=1")
    print(f'PASS D-6 #{i}: form version upgrade 1->2 failed closed into RE_REVIEW and captured v2 snapshot', flush=True)
    return {'app_id': i, 'audit': audit_view(i)}


def case_d7_missing_snapshot_legacy_compat():
    i = submit_rich(2)
    review(i, 'reviewer', 2)
    review(i, 'operator', 6)
    db(f"DELETE FROM bdap_approved_snapshot WHERE app_id={i}")
    assert audit_view(i)['latestSnapshot'] is None

    resubmit_rich(i, 3, reason='旧在途单普通补充')
    after = current(i)
    assert after['status'] == 'p' and after['task'] == 'usertask2' and after['assignee'] == 'checker', after
    reasons = json.loads(audit_view(i)['resubmitHistory'][-1]['reasons_json'])
    assert reasons == ['MISSING_SNAPSHOT'], reasons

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
        fa = pool.submit(fire, sess_a, snap_a, '并发基准')
        fb = pool.submit(fire, sess_b, snap_b, '并发修改关键范围')
        ra, rb = fa.result(), fb.result()

    wins = [(r, d, sc) for r, d, sc in [(ra, snap_a, '并发基准'), (rb, snap_b, '并发修改关键范围')] if r.get('code') == 0]
    losses = [r for r in (ra, rb) if r.get('code') != 0]
    assert len(wins) == 1 and len(losses) == 1, (ra, rb)

    _, win_data, win_scope = wins[0]
    replay = fire(sess_a, win_data, win_scope)
    assert replay.get('code') == 0 and replay.get('data') == i, replay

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


def case_d9_unavailable_and_unreadable_attachments():
    """Real disk tests: missing before approve, missing after approve + persistent missing + restore,
    READ_ERROR (directory at path), and legacy placeholder snapshot rejection."""
    out = {}

    # --- D-9a: Missing BEFORE initial approval -> blocked BEFORE engine call, zero side effects ---
    payload_a = b'pre-approve-missing-test-payload'
    hash_a = hashlib.sha256(payload_a).hexdigest()
    ia = submit_rich(2, attachment=('pre-plan.txt', payload_a))
    path_a = Path(db(f"SELECT file_path FROM bdap_attachment WHERE app_id={ia}")).resolve()
    tmp_a = path_a.with_suffix('.missing_pre')
    row_a = claim_any(ia, 'reviewer')
    path_a.rename(tmp_a)
    try:
        req_id_a, _, body_a = try_approve_claimed(ia, 'reviewer', row_a)
        assert body_a.get('code', 0) != 0 and '关键附件不可核验' in body_a.get('msg', '') and 'MISSING' in body_a.get('msg', ''), body_a
        assert current(ia)['task'] == 'usertask2', current(ia)
        assert db(f"SELECT COUNT(*) FROM bdap_recovery WHERE request_id='{req_id_a}'") == '0'
        assert db(f"SELECT COUNT(*) FROM bdap_operation WHERE request_id='{req_id_a}'") == '0'
        assert audit_view(ia)['snapshotCount'] == 0
    finally:
        tmp_a.rename(path_a)
    # After file restored, reviewer approves cleanly using the still-owned task!
    _, _, ok_a = try_approve_claimed(ia, 'reviewer', current(ia, 'reviewer', 'listProcessing'))
    assert ok_a.get('code') == 0 and current(ia)['task'] == 'opwttask', ok_a
    s_no, _, s_att = latest_snapshot_json(ia)
    assert s_no == 1 and s_att['10'] == [{'name': 'pre-plan.txt', 'size': len(payload_a), 'sha256': hash_a, 'status': 'VERIFIED'}], s_att
    review(ia, 'operator', 5)
    assert current(ia)['status'] == 'c'
    print(f'PASS D-9a #{ia}: missing critical attachment blocked initial approval BEFORE engine (0 side effects); succeeded after restore', flush=True)
    out['D9a_pre_approve_missing'] = {'app_id': ia, 'blocked_msg': body_a.get('msg'), 'sha256': hash_a}

    # --- D-9b: Approved -> returned -> missing -> RE_REVIEW -> approve blocked while still missing -> restore -> verified snap #2 -> direct ---
    payload_b = b'isolated approved test file'
    hash_b = hashlib.sha256(payload_b).hexdigest()
    ib = submit_rich(2, attachment=('test-plan.txt', payload_b))
    path_b = Path(db(f"SELECT file_path FROM bdap_attachment WHERE app_id={ib}")).resolve()
    tmp_b = path_b.with_suffix('.unavailable')
    review(ib, 'reviewer', 2)
    review(ib, 'operator', 6)

    path_b.rename(tmp_b)
    try:
        resubmit_rich(ib, 3)
        assert current(ib)['task'] == 'usertask2'
        reasons_b = json.loads(audit_view(ib)['resubmitHistory'][-1]['reasons_json'])
        assert reasons_b == ['ATTACHMENT_MISSING:10'], reasons_b

        # While STILL missing, reviewer attempts to approve -> MUST be rejected BEFORE engine advancement!
        row_b = claim_any(ib, 'reviewer')
        req_id_b, _, body_b = try_approve_claimed(ib, 'reviewer', row_b)
        assert body_b.get('code', 0) != 0 and '关键附件不可核验' in body_b.get('msg', '') and 'MISSING' in body_b.get('msg', ''), body_b
        assert current(ib)['task'] == 'usertask2'
        assert audit_view(ib)['snapshotCount'] == 1, 'Must NOT create unverified Snapshot #2 while file is missing'
        assert db(f"SELECT COUNT(*) FROM bdap_recovery WHERE request_id='{req_id_b}'") == '0'
    finally:
        tmp_b.rename(path_b)

    # File restored -> approve succeeds -> verified Snapshot #2 -> second return ordinary supplement goes DIRECT_EXECUTION!
    _, _, ok_b = try_approve_claimed(ib, 'reviewer', current(ib, 'reviewer', 'listProcessing'))
    assert ok_b.get('code') == 0 and current(ib)['task'] == 'opwttask', ok_b
    s2_no, _, s2_att = latest_snapshot_json(ib)
    assert s2_no == 2 and s2_att['10'][0] == {'name': 'test-plan.txt', 'size': len(payload_b), 'sha256': hash_b, 'status': 'VERIFIED'}, s2_att

    review(ib, 'operator', 6)
    resubmit_rich(ib, 3, reason='附件恢复后的普通补充')
    assert current(ib)['task'] == 'opwttask'
    assert json.loads(audit_view(ib)['resubmitHistory'][-1]['reasons_json']) == ['SUPPLEMENT_ONLY']
    review(ib, 'operator', 5)
    assert current(ib)['status'] == 'c'
    print(f'PASS D-9b #{ib}: post-approval missing triggered ATTACHMENT_MISSING:10, blocked re-approve while missing, recovered cleanly after restore', flush=True)
    out['D9b_post_approve_missing'] = {'app_id': ib, 'blocked_msg': body_b.get('msg'), 'audit': audit_view(ib)}

    # --- D-9c: Real READ_ERROR (file path replaced by a directory) ---
    payload_c = b'read-error-dir-fixture'
    ic = submit_rich(2, attachment=('dir-plan.txt', payload_c))
    path_c = Path(db(f"SELECT file_path FROM bdap_attachment WHERE app_id={ic}")).resolve()
    tmp_c = path_c.with_suffix('.read_err_bak')
    review(ic, 'reviewer', 2)
    review(ic, 'operator', 6)

    path_c.rename(tmp_c)
    path_c.mkdir()
    try:
        resubmit_rich(ic, 3)
        assert current(ic)['task'] == 'usertask2'
        reasons_c = json.loads(audit_view(ic)['resubmitHistory'][-1]['reasons_json'])
        assert reasons_c == ['ATTACHMENT_READ_ERROR:10'], reasons_c

        row_c = claim_any(ic, 'reviewer')
        _, _, body_c = try_approve_claimed(ic, 'reviewer', row_c)
        assert body_c.get('code', 0) != 0 and 'READ_ERROR' in body_c.get('msg', ''), body_c
        assert current(ic)['task'] == 'usertask2' and audit_view(ic)['snapshotCount'] == 1
    finally:
        path_c.rmdir()
        tmp_c.rename(path_c)

    _, _, ok_c = try_approve_claimed(ic, 'reviewer', current(ic, 'reviewer', 'listProcessing'))
    assert ok_c.get('code') == 0 and current(ic)['task'] == 'opwttask', ok_c
    review(ic, 'operator', 5)
    assert current(ic)['status'] == 'c'
    print(f'PASS D-9c #{ic}: READ_ERROR (directory at file_path) triggered ATTACHMENT_READ_ERROR:10 and blocked approve until restored', flush=True)
    out['D9c_read_error'] = {'app_id': ic, 'blocked_msg': body_c.get('msg')}

    # --- D-9d: Legacy placeholder snapshot (pre-rework status=null with old "missing:..." hash) ---
    payload_d = b'legacy-placeholder-compat'
    id_app = submit_rich(2, attachment=('legacy.txt', payload_d))
    path_d = Path(db(f"SELECT file_path FROM bdap_attachment WHERE app_id={id_app}")).resolve()
    tmp_d = path_d.with_suffix('.legacy_bak')
    review(id_app, 'reviewer', 2)
    review(id_app, 'operator', 6)
    legacy_placeholder = hashlib.sha256(f"missing:{path_d}:{len(payload_d)}".encode('utf-8')).hexdigest()
    legacy_json = json.dumps({'10': [{'name': 'legacy.txt', 'size': len(payload_d), 'sha256': legacy_placeholder}]})
    db(f"UPDATE bdap_approved_snapshot SET attachments_json='{legacy_json}' WHERE app_id={id_app} AND snapshot_no=1")

    # Even with file restored on disk, real SHA-256 != legacy placeholder -> MUST trigger RE_REVIEW (ATTACHMENT_CHANGED:10)!
    resubmit_rich(id_app, 3, reason='旧占位快照反例')
    assert current(id_app)['task'] == 'usertask2'
    reasons_d = json.loads(audit_view(id_app)['resubmitHistory'][-1]['reasons_json'])
    assert reasons_d == ['ATTACHMENT_CHANGED:10'], reasons_d
    review(id_app, 'reviewer', 2)
    s2_d, _, s2_d_att = latest_snapshot_json(id_app)
    assert s2_d == 2 and s2_d_att['10'][0]['status'] == 'VERIFIED' and s2_d_att['10'][0]['sha256'] == hashlib.sha256(payload_d).hexdigest()
    review(id_app, 'operator', 5)
    assert current(id_app)['status'] == 'c'
    print(f'PASS D-9d #{id_app}: legacy placeholder snapshot rejected (ATTACHMENT_CHANGED:10) and upgraded to VERIFIED snap #2', flush=True)
    out['D9d_legacy_placeholder'] = {'app_id': id_app, 'reasons': reasons_d}
    return out


def case_d10_business_override_and_unclassified():
    where = "form_id=1 AND form_version=1 AND form_qn_id=13"
    assert db("SELECT COUNT(*) FROM bdap_field_review_rule WHERE " + where) == '1'
    apps = {}
    try:
        # Business-specific rule (bizId=2) overrides form default (bizId=0) from SUPPLEMENT -> CRITICAL.
        db("INSERT INTO bdap_field_review_rule(biz_id,form_id,form_version,form_qn_id,impact_level,category) "
           "VALUES (2,1,1,13,'CRITICAL','SCOPE')")
        i1 = submit_rich(2)
        review(i1, 'reviewer', 2)
        review(i1, 'operator', 6)
        resubmit_rich(i1, 3, notes='业务专属覆盖变更', reason='初始申请')
        assert current(i1)['task'] == 'usertask2'
        r1 = json.loads(audit_view(i1)['resubmitHistory'][-1]['reasons_json'])
        assert r1 == ['CRITICAL_FIELD_CHANGED:13'], r1
        review(i1, 'reviewer', 2)
        review(i1, 'operator', 5)
        assert current(i1)['status'] == 'c'
        apps['biz_override'] = {'app_id': i1, 'reasons': r1}

        # Unclassified field (delete rule for qn 13) -> fail-closed UNCLASSIFIED_FIELD_CHANGED:13.
        db("DELETE FROM bdap_field_review_rule WHERE " + where)
        i2 = submit_rich(2)
        review(i2, 'reviewer', 2)
        review(i2, 'operator', 6)
        resubmit_rich(i2, 3, notes='未分类字段变更', reason='初始申请')
        assert current(i2)['task'] == 'usertask2'
        r2 = json.loads(audit_view(i2)['resubmitHistory'][-1]['reasons_json'])
        assert r2 == ['UNCLASSIFIED_FIELD_CHANGED:13'], r2
        review(i2, 'reviewer', 2)
        review(i2, 'operator', 5)
        assert current(i2)['status'] == 'c'
        apps['unclassified'] = {'app_id': i2, 'reasons': r2}
    finally:
        db("DELETE FROM bdap_field_review_rule WHERE " + where + " AND biz_id=2;"
           "INSERT IGNORE INTO bdap_field_review_rule(biz_id,form_id,form_version,form_qn_id,impact_level,category) "
           "VALUES (0,1,1,13,'SUPPLEMENT','EXPLANATION');")
    print(f"PASS D-10 #{apps['biz_override']['app_id']}/#{apps['unclassified']['app_id']}: business override & unclassified field fail-closed verified", flush=True)
    return apps


def case_d13_upload_text_injection_blocked():
    """Verify upload question (#10) rejects text parameters (both non-empty and empty "") across
    /add, /edit/3, and /edit/2 in 0-, 1-, and 2-attachment states with zero engine/DB side effects."""
    out = {}

    # D-13a: POST /add with text param for upload field #10 (non-empty and empty) -> blocked before engine.
    for val in ('伪造文本', ''):
        req_id = operation()
        before_apps = int(db("SELECT COUNT(*) FROM bdap_app"))
        _, body = post_raw('admin', 'add',
                           data=dict(bizId=2, formId=1, requestId=req_id),
                           files={'1': (None, '正常事项'), '2': (None, '正常说明'), '10': (None, val)})
        assert body.get('code', 0) != 0 and '附件字段不能以文本形式提交' in body.get('msg', ''), body
        assert int(db("SELECT COUNT(*) FROM bdap_app")) == before_apps
        assert db(f"SELECT COUNT(*) FROM bdap_operation WHERE request_id='{req_id}'") == '0'
        assert db(f"SELECT COUNT(*) FROM bdap_recovery WHERE request_id='{req_id}'") == '0'
    out['D13a_add_blocked'] = True

    def assert_resubmit_upload_text_blocked(app_id, action_code, expected_att_ans_rows, expected_vals):
        for val in ('伪造文本篡改', ''):
            row = current(app_id)
            data = dict(snapshot(row), formId=1)
            req_id = data['requestId']
            files = {'1': (None, '上传注入测试'), '2': (None, '补充说明'), '10': (None, val),
                     '11': (None, '受控只读'), '12': (None, '02:00~04:00'), '13': (None, '无')}
            _, body = post_raw('admin', f'edit/{action_code}', data=data, files=files)
            assert body.get('code', 0) != 0 and '附件字段不能以文本形式提交' in body.get('msg', ''), body
            assert db(f"SELECT COUNT(*) FROM bdap_operation WHERE request_id='{req_id}'") == '0'
            assert db(f"SELECT COUNT(*) FROM bdap_recovery WHERE request_id='{req_id}'") == '0'
            assert current(app_id)['taskId'] == row['taskId']
            actual_rows = db(f"SELECT ans_value FROM bdap_form_qn_ans WHERE app_id={app_id} AND form_qn_id=10 ORDER BY id").splitlines()
            actual_rows = [r for r in actual_rows if r != '']
            assert len(actual_rows) == expected_att_ans_rows and actual_rows == expected_vals, (actual_rows, expected_vals)

    # D-13b: 0-attachment app on RETURNED (/edit/3)
    i0 = submit_rich(2, scope='上传注入测试', attachment=None)
    review(i0, 'reviewer', 2)
    review(i0, 'operator', 6)
    assert_resubmit_upload_text_blocked(i0, 3, 0, [])
    resubmit_rich(i0, 3, scope='上传注入测试', reason='合法普通补充')
    assert current(i0)['task'] == 'opwttask'
    review(i0, 'operator', 5)
    assert current(i0)['status'] == 'c'
    out['D13b_zero_att'] = i0

    # D-13c: 1-attachment app on RETURNED (/edit/3)
    i1 = submit_rich(2, scope='上传注入测试', attachment=('orig.txt', b'orig-bytes'))
    review(i1, 'reviewer', 2)
    review(i1, 'operator', 6)
    assert_resubmit_upload_text_blocked(i1, 3, 1, ['orig.txt'])
    resubmit_rich(i1, 3, scope='上传注入测试', reason='合法普通补充')
    assert current(i1)['task'] == 'opwttask'
    review(i1, 'operator', 5)
    assert current(i1)['status'] == 'c'
    out['D13c_one_att'] = i1

    # D-13d: 2-attachment app on BOTH RETURNED (/edit/3) and REJECTED (/edit/2)
    i2 = submit_rich(2, scope='上传注入测试', attachment=('att1.txt', b'bytes-one'))
    review(i2, 'reviewer', 2)
    review(i2, 'operator', 6)
    resubmit_rich(i2, 3, scope='上传注入测试', attachment=('att2.txt', b'bytes-two'))
    assert current(i2)['task'] == 'usertask2'
    review(i2, 'reviewer', 1)  # REJECT -> test /edit/2 with 2 attachments!
    assert_resubmit_upload_text_blocked(i2, 2, 2, ['att1.txt', 'att2.txt'])
    resubmit_rich(i2, 2, scope='上传注入测试', reason='合法驳回重提')
    review(i2, 'reviewer', 2)
    review(i2, 'operator', 6)  # RETURN -> test /edit/3 with 2 attachments!
    assert_resubmit_upload_text_blocked(i2, 3, 2, ['att1.txt', 'att2.txt'])
    resubmit_rich(i2, 3, scope='上传注入测试', reason='合法二次普通补充')
    assert current(i2)['task'] == 'opwttask'
    review(i2, 'operator', 5)
    assert current(i2)['status'] == 'c'
    out['D13d_two_att'] = i2
    print(f'PASS D-13 #{i0}/#{i1}/#{i2}: upload field text params blocked across /add, /edit/2, /edit/3 (0/1/2 attachments, 0 side effects)', flush=True)
    return out


def case_d14_missing_attachment_reject_and_reupload():
    """Verify reject->reupload recovery path when a critical attachment is physically lost:
    D-14a: lost -> blocked -> reject -> re-upload valid new file -> approve succeeds & writes VERIFIED snap -> next ordinary supplement direct.
    D-14b: lost -> blocked -> reject -> resubmit WITHOUT uploading new file -> approve STILL blocked before engine."""
    out = {}

    # --- D-14a: Reject + re-upload new valid file -> unblocked cleanly! ---
    p_old = b'lost-original-file-payload'
    p_new = b'valid-replacement-file-payload'
    h_new = hashlib.sha256(p_new).hexdigest()
    ia = submit_rich(2, attachment=('lost-old.txt', p_old))
    path_old = Path(db(f"SELECT file_path FROM bdap_attachment WHERE app_id={ia}")).resolve()
    tmp_old = path_old.with_suffix('.perm_lost')
    review(ia, 'reviewer', 2)
    review(ia, 'operator', 6)

    path_old.rename(tmp_old)
    try:
        resubmit_rich(ia, 3)
        assert current(ia)['task'] == 'usertask2'
        assert json.loads(audit_view(ia)['resubmitHistory'][-1]['reasons_json']) == ['ATTACHMENT_MISSING:10']

        # Approve blocked while missing
        row_a = claim_any(ia, 'reviewer')
        _, _, blk = try_approve_claimed(ia, 'reviewer', row_a)
        assert blk.get('code', 0) != 0 and '关键附件不可核验' in blk.get('msg', ''), blk

        # Reviewer follows error prompt and REJECTS (action=1) using the already-claimed task
        form = request('reviewer', f'bdap/bdapForm/render-check-form/1/{ia}')
        sec, = form['bdapformSec']
        qn, = [q for q in form['bdapformQn'] if q['formSecId'] == sec['id']]
        rej_data = snapshot(current(ia, 'reviewer', 'listProcessing'))
        rej_data[str(qn['id'])] = '旧附件丢失，请重新上传'
        request('reviewer', APP + f'submit-check-form/{ia}/1/1', data=rej_data)
        assert current(ia)['status'] == 'r'

        # Applicant re-uploads valid replacement file via edit/2 (while old file REMAINS physically missing!)
        resubmit_rich(ia, 2, reason='重新上传合法新附件', attachment=('valid-new.txt', p_new))
        assert current(ia)['task'] == 'usertask2'

        # Reviewer approves -> MUST succeed using new active VERIFIED attachment!
        review(ia, 'reviewer', 2)
        assert current(ia)['task'] == 'opwttask'
        s2_no, _, s2_att = latest_snapshot_json(ia)
        assert s2_no == 2 and s2_att['10'] == [{'name': 'valid-new.txt', 'size': len(p_new), 'sha256': h_new, 'status': 'VERIFIED'}], s2_att
        assert db(f"SELECT COUNT(*) FROM bdap_attachment WHERE app_id={ia}") == '2'

        # Next return -> ordinary supplement (old file STILL physically missing!) -> DIRECT_EXECUTION!
        review(ia, 'operator', 6)
        resubmit_rich(ia, 3, reason='基于新附件的普通补充')
        assert current(ia)['task'] == 'opwttask'
        assert json.loads(audit_view(ia)['resubmitHistory'][-1]['reasons_json']) == ['SUPPLEMENT_ONLY']
        review(ia, 'operator', 5)
        assert current(ia)['status'] == 'c'
    finally:
        if tmp_old.exists():
            tmp_old.rename(path_old)
    print(f'PASS D-14a #{ia}: missing attachment -> reject -> re-upload new file -> VERIFIED snap #2 -> subsequent supplement direct', flush=True)
    out['D14a_reject_reupload'] = {'app_id': ia, 'new_sha256': h_new}

    # --- D-14b: Reject + resubmit WITHOUT new file -> approve STILL blocked! ---
    p_b = b'still-missing-no-reupload'
    ib = submit_rich(2, attachment=('no-reupload.txt', p_b))
    path_b = Path(db(f"SELECT file_path FROM bdap_attachment WHERE app_id={ib}")).resolve()
    tmp_b = path_b.with_suffix('.still_lost')
    review(ib, 'reviewer', 2)
    review(ib, 'operator', 6)

    path_b.rename(tmp_b)
    try:
        resubmit_rich(ib, 3)
        assert current(ib)['task'] == 'usertask2'
        review(ib, 'reviewer', 1)  # REJECT
        assert current(ib)['status'] == 'r'
        # Applicant resubmits WITHOUT uploading any replacement file
        resubmit_rich(ib, 2, reason='未重传附件直接重提', attachment=None)
        assert current(ib)['task'] == 'usertask2'

        row_b = claim_any(ib, 'reviewer')
        req_b, _, blk_b = try_approve_claimed(ib, 'reviewer', row_b)
        assert blk_b.get('code', 0) != 0 and '关键附件不可核验' in blk_b.get('msg', '') and 'MISSING' in blk_b.get('msg', ''), blk_b
        assert current(ib)['task'] == 'usertask2'
        assert db(f"SELECT COUNT(*) FROM bdap_recovery WHERE request_id='{req_b}'") == '0'
        assert audit_view(ib)['snapshotCount'] == 1
    finally:
        tmp_b.rename(path_b)
    _, _, ok_b = try_approve_claimed(ib, 'reviewer', current(ib, 'reviewer', 'listProcessing'))
    assert ok_b.get('code') == 0 and current(ib)['task'] == 'opwttask', ok_b
    review(ib, 'operator', 5)
    assert current(ib)['status'] == 'c'
    print(f'PASS D-14b #{ib}: missing attachment -> reject -> resubmit without upload STILL blocked approval until restored', flush=True)
    out['D14b_reject_without_upload_still_blocked'] = {'app_id': ib, 'blocked_msg': blk_b.get('msg')}
    return out


def case_d15_common_scope_and_schema_explain():
    """Verify it-COMMON (bizId=1, no opwttask) is NOT blocked by Batch D when enabled=true,
    and verify schema alignment + EXPLAIN index usage (type=ref) on bdap_form_qn_ans & bdap_attachment."""
    # D-15a: it-COMMON (bizId=1) with missing attachment approves normally under --rereview-enabled=true
    ic = submit_rich(1, attachment=('common-att.txt', b'common-flow-file'))
    path_c = Path(db(f"SELECT file_path FROM bdap_attachment WHERE app_id={ic}")).resolve()
    tmp_c = path_c.with_suffix('.common_missing')
    path_c.rename(tmp_c)
    try:
        review(ic, 'reviewer', 2)
        assert current(ic)['status'] == 'c', current(ic)
        assert db(f"SELECT COUNT(*) FROM bdap_approved_snapshot WHERE app_id={ic}") == '0'
        assert db(f"SELECT COUNT(*) FROM bdap_resubmit_audit WHERE app_id={ic}") == '0'
    finally:
        tmp_c.rename(path_c)

    # D-15b: Schema checks (no redundant ix_snapshot_app_latest; CHAR(36) ascii_bin request_id; supporting indexes present)
    dup_idx = int(db("SELECT COUNT(*) FROM information_schema.statistics "
                     "WHERE table_schema='bocit_local' AND table_name='bdap_approved_snapshot' AND index_name='ix_snapshot_app_latest'"))
    assert dup_idx == 0, f"Redundant index ix_snapshot_app_latest still exists: {dup_idx}"

    for tbl in ('bdap_approved_snapshot', 'bdap_resubmit_audit'):
        col_info = db(f"SELECT COLUMN_TYPE, CHARACTER_SET_NAME, COLLATION_NAME FROM information_schema.columns "
                      f"WHERE table_schema='bocit_local' AND table_name='{tbl}' AND column_name='request_id'")
        assert col_info == 'char(36)\tascii\tascii_bin', (tbl, col_info)

    exp_ans = db(f"EXPLAIN SELECT id, form_qn_id, ans_value FROM bdap_form_qn_ans WHERE app_id={ic} ORDER BY id ASC")
    exp_att = db(f"EXPLAIN SELECT att.id, ans.form_qn_id, att.file_name, att.file_path, att.file_size "
                 f"FROM bdap_attachment att JOIN bdap_form_qn_ans ans ON ans.id = att.form_qn_ans_id "
                 f"WHERE att.app_id={ic} ORDER BY att.id ASC")
    assert 'ix_qn_ans_app_id' in exp_ans and '\tref\t' in exp_ans, exp_ans
    assert 'ix_attachment_app_id' in exp_att and '\tref\t' in exp_att, exp_att
    print(f'PASS D-15 #{ic}: it-COMMON excluded from Batch D gate; schema aligned (char(36) ascii_bin, 0 redundant idx); EXPLAIN uses ref on ix_qn_ans_app_id & ix_attachment_app_id', flush=True)
    return {'common_app_id': ic, 'explain_answers': exp_ans, 'explain_attachments': exp_att}


def case_d11_disabled_mode():
    """Verify default disabled mode preserves pre-D routing, writes 0 snapshots/audits, and hides re-review UI notice."""
    setup_test_fields()
    i = submit_rich(2, perm='原权限', attachment=('disabled-plan.txt', b'disabled-payload'))
    path_f = Path(db(f"SELECT file_path FROM bdap_attachment WHERE app_id={i}")).resolve()
    tmp_f = path_f.with_suffix('.disabled_bak')
    # Even if file is missing while disabled, pre-D approval proceeds normally without blocking.
    path_f.rename(tmp_f)
    try:
        review(i, 'reviewer', 2)
    finally:
        tmp_f.rename(path_f)
    review(i, 'operator', 6)

    edit_html = request('admin', APP + f'edit/{i}')
    a = audit_view(i)
    assert a['enabled'] is False and a['snapshotCount'] == 0 and a['resubmitHistory'] == [], a
    assert '复审提示' not in edit_html and '系统将自动转回审批复审' not in edit_html, 'Disabled edit page must NOT show re-review notice'

    resubmit_rich(i, 3, perm='关闭开关后改动权限')
    assert current(i)['task'] == 'opwttask', current(i)
    review(i, 'operator', 5)
    assert current(i)['status'] == 'c'
    assert db(f"SELECT COUNT(*) FROM bdap_approved_snapshot WHERE app_id={i}") == '0'
    assert db(f"SELECT COUNT(*) FROM bdap_resubmit_audit WHERE app_id={i}") == '0'
    print(f'PASS D-11 #{i}: disabled default hides UI notice, preserves pre-D direct routing, writes 0 snapshots/audits', flush=True)
    return {'app_id': i, 'audit': a, 'notice_hidden': True}


def case_d12_recovery_mode():
    """Run under --recovery-test --rereview-enabled=true:
    D-12a: Lost reply on critical RESUBMIT + lost reply on RE_REVIEW approval -> HISTORY_REPAIRED, single write.
    D-12b: File disappears AFTER engine advancement & BEFORE commit -> RETRY_LOCAL_COMMIT (no fake snapshot),
           restoring file completes DONE (HISTORY_REPAIRED) with verified snapshot and single engine call.
    """
    from verify_recovery import assert_pending, call, check_done, counts, events, faults, relay, wait
    setup_test_fields()
    res = {}

    with relay():
        # --- D-12a: Double lost replies ---
        i = submit_rich(2)
        review(i, 'reviewer', 2)
        review(i, 'operator', 6)

        req = dict(snapshot(current(i)), formId=1)
        files = {'1': (None, '恢复场景新范围'), '2': (None, '说明'), '11': (None, '受控只读'), '12': (None, '02:00~04:00'), '13': (None, '无')}
        k1 = req['requestId']
        faults[k1, 'completeTask'] = 'timeout'
        assert_pending(call('admin', 'edit/3', req, files=files), k1)
        check_done(i, k1, 'HISTORY_REPAIRED')
        assert call('admin', 'edit/3', req, files=files)['code'] == 0
        a1 = audit_view(i)
        assert counts[k1, 'completeTask'] == 1 and current(i)['task'] == 'usertask2' and len(a1['resubmitHistory']) == 1 and a1['snapshotCount'] == 1, a1

        req2 = dict(snapshot(claim_any(i, 'reviewer')))
        req2['3'] = '复审同意'
        k2 = req2['requestId']
        faults[k2, 'completeTask'] = 'timeout'
        path2 = f'submit-check-form/{i}/1/2'
        assert_pending(call('reviewer', path2, req2), k2)
        check_done(i, k2, 'HISTORY_REPAIRED')
        assert call('reviewer', path2, req2)['code'] == 0
        a2 = audit_view(i)
        assert counts[k2, 'completeTask'] == 1 and current(i)['task'] == 'opwttask' and a2['snapshotCount'] == 2 and len(a2['resubmitHistory']) == 1, a2
        review(i, 'operator', 5)
        assert current(i)['status'] == 'c'
        print(f'PASS D-12a #{i}: double lost reply repaired (HISTORY_REPAIRED), 1 completeTask each, 1 audit, 2 verified snapshots', flush=True)
        res['D12a_double_lost_reply'] = {'app_id': i, 'audit': a2}

        # --- D-12b: File disappears AFTER engine advancement & BEFORE commit -> RETRY_LOCAL_COMMIT -> restore -> DONE ---
        payload = b'mid-recovery-vanish-test-file'
        digest = hashlib.sha256(payload).hexdigest()
        i2 = submit_rich(2, attachment=('mid-rec.txt', payload))
        path_f = Path(db(f"SELECT file_path FROM bdap_attachment WHERE app_id={i2}")).resolve()
        tmp_f = path_f.with_suffix('.mid_rec_missing')

        row2 = claim_any(i2, 'reviewer')
        req3 = dict(snapshot(row2))
        req3['3'] = '同意进入执行'
        k3 = req3['requestId']
        # Timeout engine reply -> prepare() saw valid file, engine ALREADY completed usertask2, local commit hasn't run!
        faults[k3, 'completeTask'] = 'timeout'
        assert_pending(call('reviewer', f'submit-check-form/{i2}/1/2', req3), k3)
        assert counts[k3, 'completeTask'] == 1

        # Remove file BEFORE recovery retries commit!
        path_f.rename(tmp_f)
        try:
            db(f"UPDATE bdap_recovery SET due_at=NOW(3) WHERE request_id='{k3}' AND state='RETRY'")
            deadline = time.time() + 15
            saw_local_commit_retry = False
            while time.time() < deadline:
                ev = events(k3)
                if 'RETRY_LOCAL_COMMIT' in ev:
                    saw_local_commit_retry = True
                    break
                time.sleep(0.25)
            assert saw_local_commit_retry, f"Expected RETRY_LOCAL_COMMIT while file missing, got events: {events(k3)}"
            # Confirm NO fake snapshot written, app NOT advanced to opwttask, engine NOT called a 2nd time!
            assert audit_view(i2)['snapshotCount'] == 0, audit_view(i2)
            assert current(i2)['task'] == 'usertask2', current(i2)
            assert counts[k3, 'completeTask'] == 1, counts[k3, 'completeTask']
            ev_while_missing = events(k3)
        finally:
            tmp_f.rename(path_f)

        # Now file is restored -> speed up next retry -> commits cleanly via HISTORY_REPAIRED with VERIFIED snapshot!
        db(f"UPDATE bdap_recovery SET due_at=NOW(3) WHERE request_id='{k3}' AND state='RETRY'")
        done_row = wait(k3)
        assert done_row['attempts'] >= 3 and done_row['resolution'] == 'HISTORY_REPAIRED' and done_row['app_id'] == i2, done_row
        assert db(f"SELECT COUNT(*) FROM bocit_workflow.wf_operation WHERE request_id='{k3}' AND phase='COMPLETE' "
                  f"AND instance_id='{done_row['execution_id']}' AND task_id='{done_row['task_id']}'") == '1'
        assert db(f"SELECT COUNT(*) FROM bdap_recovery WHERE request_id='{k3}' AND payload IS NULL AND blocked_app IS NULL") == '1'
        assert counts[k3, 'completeTask'] == 1, 'Restored recovery must NOT re-call engine completeTask'
        assert current(i2)['task'] == 'opwttask', current(i2)
        s_no, _, s_att = latest_snapshot_json(i2)
        assert s_no == 1 and s_att['10'] == [{'name': 'mid-rec.txt', 'size': len(payload), 'sha256': digest, 'status': 'VERIFIED'}], s_att
        review(i2, 'operator', 5)
        assert current(i2)['status'] == 'c'
        print(f'PASS D-12b #{i2}: mid-recovery missing file deferred commit (RETRY_LOCAL_COMMIT, 0 fake snap), restored -> HISTORY_REPAIRED verified snap #1', flush=True)
        res['D12b_mid_recovery_missing_file'] = {
            'app_id': i2,
            'events_while_missing': ev_while_missing,
            'final_events': events(k3),
            'sha256': digest,
        }
    return res


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--mode', choices=('enabled', 'disabled', 'recovery'), default='enabled')
    parser.add_argument('--out', default=str(ROOT / 'docs/approval/round2/d-rework/rereview-results.json'))
    args = parser.parse_args()

    for u in ('admin', 'reviewer', 'lead', 'operator', 'outside'):
        request(u, APP + 'listPending', data={'pageNum': 1, 'pageSize': 1})

    if args.mode == 'disabled':
        report = {'D11_disabled_default': case_d11_disabled_mode()}
    elif args.mode == 'recovery':
        report = {'D12_recovery': case_d12_recovery_mode()}
    else:
        setup_test_fields()
        report = {
            'D1_supplement_only': case_d1_supplement_only(),
            'D2_critical_change_and_reject': case_d2_critical_change_and_reject_preserves_snapshot(),
            'D3a_clear_critical_field_and_restore': case_d3_clear_critical_field_and_restore(),
            'D3b_clear_edge_semantics': case_d3b_clear_edge_semantics(),
            'D4_attachment_same_size_replace_vs_unchanged': case_d4_attachment_same_size_replace_vs_unchanged(),
            'D5_multilevel_repeated_returns': case_d5_multilevel_repeated_returns(),
            'D6_form_version_upgrade': case_d6_form_version_upgrade(),
            'D7_missing_snapshot_legacy': case_d7_missing_snapshot_legacy_compat(),
            'D8_concurrent_edit_and_security': case_d8_concurrent_edit_and_security(),
            'D9_unavailable_and_unreadable_attachments': case_d9_unavailable_and_unreadable_attachments(),
            'D10_business_override_and_unclassified': case_d10_business_override_and_unclassified(),
            'D13_upload_text_injection_blocked': case_d13_upload_text_injection_blocked(),
            'D14_missing_attachment_reject_reupload': case_d14_missing_attachment_reject_and_reupload(),
            'D15_common_scope_and_schema_explain': case_d15_common_scope_and_schema_explain(),
        }

    out_path = Path(args.out)
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_text(json.dumps(report, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    print(f'PASS verify_rereview --mode {args.mode} ->', out_path, flush=True)


if __name__ == '__main__':
    main()
