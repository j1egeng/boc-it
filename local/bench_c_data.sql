-- Batch C deterministic synthetic dataset (10k or 100k via @size).
-- Covers: status (p/c/r/rt/x), owner_id, multi-role, cross-dept, tied submitted_time,
-- self-submitted exclusion, repeated approvals on the same application, and empty-result user.
CREATE TEMPORARY TABLE nums(n INT PRIMARY KEY);
SET SESSION cte_max_recursion_depth=100001;
INSERT INTO nums WITH RECURSIVE seq(n) AS (
  SELECT 1 UNION ALL SELECT n+1 FROM seq WHERE n < @size
) SELECT n FROM seq;

-- Ensure department 102 is 'OTHER' so user 44 ('outside') exercises cross-department filtering.
UPDATE sys_dept SET dept_name='OTHER' WHERE dept_id=102;

-- Ensure extra benchmark users exist:
-- user 45 (Reviewer B, ITD checker) for reviewer name variety
-- user 47 (Empty User, ITD, empty_role) for guaranteed empty-result list checks
INSERT INTO sys_role(role_id,role_name,role_key,role_sort,data_scope,status,del_flag)
 SELECT 47,'空结果角色','empty_role',6,'1','0','0'
 WHERE NOT EXISTS (SELECT 1 FROM sys_role WHERE role_id=47 OR role_key='empty_role');

INSERT INTO sys_user(user_id,dept_id,login_name,user_name,user_type,password,salt,status,del_flag)
 SELECT 45,101,'bench45','Reviewer B','00',MD5(CONCAT('bench45','BocitDemo8!','local45')),'local45','0','0'
 WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE user_id=45 OR login_name='bench45');
INSERT INTO sys_user_role(user_id,role_id)
 SELECT 45,2 WHERE NOT EXISTS (SELECT 1 FROM sys_user_role WHERE user_id=45 AND role_id=2);

INSERT INTO sys_user(user_id,dept_id,login_name,user_name,user_type,password,salt,status,del_flag)
 SELECT 47,101,'emptyuser','Empty User','00',MD5(CONCAT('emptyuser','BocitDemo8!','local47')),'local47','0','0'
 WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE user_id=47 OR login_name='emptyuser');
INSERT INTO sys_user_role(user_id,role_id)
 SELECT 47,47 WHERE NOT EXISTS (SELECT 1 FROM sys_user_role WHERE user_id=47 AND role_id=47);

-- Clean seeded demo apps so the synthetic corpus has exact @size rows (id 1..@size).
DELETE FROM bdap_inbox;
DELETE FROM bdap_recovery_event;
DELETE FROM bdap_recovery;
DELETE FROM bdap_operation;
DELETE FROM bdap_comment;
DELETE FROM bdap_form_qn_ans;
DELETE FROM bdap_app;

-- Pattern by n % 10 (and finer modulos):
--   0: Pending ITD checker (status='p', owner=NULL). Every 5th (n%50=0) created by reviewer(2) [self-excluded!].
--   1: Pending ITD lead (status='p', owner=NULL).
--   2: Pending OTHER checker (status='p', owner=NULL) [cross-dept; visible to outside(44), excluded for ITD].
--   3: Processing ITD checker (status='p', claimed):
--        n%20=3  -> owner_id=2  ('Local Reviewer')     [5% of @size]
--        n%20=13 -> owner_id=43 ('Local Reviewer Two') [5% of @size]
--   4: Completed (status='c') with TWO distinct ITD checker comments per app (repeated approval test!).
--   5: Completed (status='c') with OTHER checker comment (cross-dept processed).
--   6: Completed (status='c') with ITD lead comment.
--   7: If n%40=7 -> Processing ITD developer owned by dispatcher(46) [multi-role processing!];
--      else Completed (status='c') with ITD lead comment.
--   8: If n%40=8 -> Pending ITD developer (status='p', owner=NULL) [multi-role pending for dispatcher(46)!];
--      else Completed (status='c') with ITD lead comment.
--   9: Non-'p' statuses to exercise status='p' filter even when owner IS NULL:
--        n%50=9  -> status='r'  (rejected, assign_group='ITD', assignee='developer', owner=NULL, task='usertask1')
--        n%50=19 -> status='rt' (returned, assign_group='ITD', assignee='developer', owner=NULL, task='usertask1')
--        n%50=29 -> status='x'  (closed, assign_group=NULL, assignee=NULL, owner=NULL, task=NULL)
--        else    -> status='c'  (completed)
-- Tied submitted_time: FLOOR(n/4)*4 seconds => 4 consecutive IDs share identical timestamps!
-- Business variety: biz_id = 1 + (n % 3) across all 3 seeded business types.
INSERT INTO bdap_app(
    id, version, biz_id, workflow_id, execution_id, ref_no, assignee_id, status,
    submitted_time, submitted_dep, finished_time, finished_dep,
    app_created_by, app_created_time, assignee, assign_group, owner, owner_id, task, task_id
)
SELECT
    n,
    1,
    1 + (n % 3),
    'bench-c',
    CONCAT('benchc-', n),
    CONCAT('BC-', LPAD(n, 7, '0')),
    1,
    CASE
        WHEN n % 10 IN (0, 1, 2, 3) THEN 'p'
        WHEN n % 40 IN (7, 8) THEN 'p'
        WHEN n % 50 = 9 THEN 'r'
        WHEN n % 50 = 19 THEN 'rt'
        WHEN n % 50 = 29 THEN 'x'
        ELSE 'c'
    END,
    TIMESTAMPADD(SECOND, FLOOR(n / 4) * 4, '2025-01-01 00:00:00'),
    101,
    CASE
        WHEN n % 10 IN (0, 1, 2, 3) OR n % 40 IN (7, 8) OR n % 50 IN (9, 19) THEN NULL
        ELSE TIMESTAMPADD(MINUTE, 15, TIMESTAMPADD(SECOND, FLOOR(n / 4) * 4, '2025-01-01 00:00:00'))
    END,
    CASE
        WHEN n % 10 IN (0, 1, 2, 3) OR n % 40 IN (7, 8) OR n % 50 IN (9, 19) THEN NULL
        ELSE 'ITD'
    END,
    IF(n % 50 = 0, 2, 1),
    TIMESTAMPADD(SECOND, FLOOR(n / 4) * 4, '2025-01-01 00:00:00'),
    CASE
        WHEN n % 10 = 0 THEN 'checker'
        WHEN n % 10 = 1 THEN 'lead'
        WHEN n % 10 = 2 THEN 'checker'
        WHEN n % 10 = 3 THEN 'checker'
        WHEN n % 40 IN (7, 8) THEN 'developer'
        WHEN n % 50 IN (9, 19) THEN 'developer'
        ELSE NULL
    END,
    CASE
        WHEN n % 10 = 2 THEN 'OTHER'
        WHEN n % 10 IN (0, 1, 3) OR n % 40 IN (7, 8) OR n % 50 IN (9, 19) THEN 'ITD'
        ELSE NULL
    END,
    CASE
        WHEN n % 20 = 3 THEN 'Local Reviewer'
        WHEN n % 20 = 13 THEN 'Local Reviewer Two'
        WHEN n % 40 = 7 THEN 'Local Dispatcher'
        ELSE NULL
    END,
    CASE
        WHEN n % 20 = 3 THEN 2
        WHEN n % 20 = 13 THEN 43
        WHEN n % 40 = 7 THEN 46
        ELSE NULL
    END,
    CASE
        WHEN n % 10 IN (0, 1, 2, 3) OR n % 40 IN (7, 8) THEN 'usertask2'
        WHEN n % 50 IN (9, 19) THEN 'usertask1'
        ELSE NULL
    END,
    CASE
        WHEN n % 10 IN (0, 1, 2, 3) OR n % 40 IN (7, 8) OR n % 50 IN (9, 19) THEN CONCAT('tc-', n)
        ELSE NULL
    END
FROM nums;

-- 1. Submission comment for every app (100k rows at 100k scale).
INSERT INTO bdap_comment(app_id, version, action_type, action_event, created_by, created_time, assignee, assign_group)
SELECT id, 1, '0', 'make', app_created_by, submitted_time, 'developer', 'ITD' FROM bdap_app;

-- 2. Review comments (60k rows at 100k scale -> total 160k comment rows!).
-- First review for n % 10 in (4, 5, 6, 7, 8) (50% of apps = 50k rows at 100k).
INSERT INTO bdap_comment(app_id, version, action_type, action_event, created_by, created_time, assignee, assign_group)
SELECT
    id, 1, '2', 'check',
    CASE
        WHEN id % 20 = 4 THEN 2
        WHEN id % 10 = 4 THEN 45
        WHEN id % 10 = 5 THEN 44
        ELSE 41
    END,
    TIMESTAMPADD(MINUTE, 5, submitted_time),
    CASE
        WHEN id % 10 IN (4, 5) THEN 'checker'
        ELSE 'lead'
    END,
    IF(id % 10 = 5, 'OTHER', 'ITD')
FROM bdap_app
WHERE id % 10 IN (4, 5, 6, 7, 8);

-- Second review on the SAME application for n % 10 = 4 (10% of apps = 10k rows at 100k -> total 160k comments!).
-- Guarantees repeated approvals on identical app_id for listProcessedApp!
INSERT INTO bdap_comment(app_id, version, action_type, action_event, created_by, created_time, assignee, assign_group)
SELECT
    id, 1, '2', 'check',
    43,
    TIMESTAMPADD(MINUTE, 10, submitted_time),
    'checker',
    'ITD'
FROM bdap_app
WHERE id % 10 = 4;

ANALYZE TABLE bdap_app, bdap_comment, sys_user, sys_user_role, sys_dept, bdap_business;
