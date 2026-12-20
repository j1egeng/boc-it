-- A deterministic read-only workload after seeding. Only run in a new benchmark database.
CREATE TEMPORARY TABLE nums(n INT PRIMARY KEY);
SET SESSION cte_max_recursion_depth=100001;
INSERT INTO nums WITH RECURSIVE seq(n) AS (
  SELECT 1 UNION ALL SELECT n+1 FROM seq WHERE n < @size
) SELECT n FROM seq;

-- Different application times make the baseline and indexed order directly comparable.
-- 10% unclaimed checker tasks. Every fifth one was submitted by the logged-in reviewer.
INSERT INTO bdap_app(id,version,biz_id,workflow_id,execution_id,ref_no,assignee_id,status,
    submitted_time,submitted_dep,app_created_by,app_created_time,assignee,assign_group,owner,task)
SELECT n,1,1,'bench',CONCAT('case-',n),CONCAT('TEST-',LPAD(n,7,'0')),1,
    IF(n%10<4,'p','c'),TIMESTAMPADD(SECOND,n,'2025-01-01'),101,
    IF(n%50=0,2,1),TIMESTAMPADD(SECOND,n,'2025-01-01'),
    CASE n%10 WHEN 0 THEN 'checker' WHEN 1 THEN 'lead' WHEN 2 THEN 'checker' WHEN 3 THEN 'checker' END,
    CASE WHEN n%10=2 THEN 'OTHER' WHEN n%10<4 THEN 'ITD' END,
    IF(n%10=3,'Someone',NULL), IF(n%10<4,'usertask2',NULL)
FROM nums;

INSERT INTO bdap_comment(app_id,version,action_type,action_event,created_by,created_time,assignee,assign_group)
SELECT id,1,'0','make',app_created_by,submitted_time,'developer','ITD' FROM bdap_app;
INSERT INTO sys_user(user_id,dept_id,login_name,user_name,user_type,status) VALUES (45,101,'bench45','Reviewer B','00','1');
INSERT INTO sys_user_role VALUES (45,2);
INSERT INTO bdap_comment(app_id,version,action_type,action_event,created_by,created_time,assignee,assign_group)
SELECT id,1,'2','check',IF(id%20=4,2,IF(id%10=4,45,41)),TIMESTAMPADD(MINUTE,5,submitted_time),
   IF(id%10 IN (4,5),'checker','lead'),IF(id%10=5,'OTHER','ITD')
FROM bdap_app WHERE id%10>=4;
ANALYZE TABLE bdap_app,bdap_comment;
