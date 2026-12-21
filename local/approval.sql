-- Local MySQL. run.py installs the two nullable columns before this script.
CREATE TABLE IF NOT EXISTS bdap_operation (
 request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
 actor_id BIGINT NOT NULL, fingerprint CHAR(64) NOT NULL, action VARCHAR(32) NOT NULL,
 task_id VARCHAR(100), expected_version INT, app_id INT,
 created_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 INDEX ix_operation_app (app_id, created_time)
) ENGINE=InnoDB;

-- A second checker for the local concurrency demonstration.
INSERT INTO sys_user(user_id,dept_id,login_name,user_name,user_type,password,salt)
 SELECT 43,101,'reviewer2','Local Reviewer Two','00',MD5(CONCAT('reviewer2','BocitDemo8!','local43')),'local43'
 WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE user_id=43 OR login_name='reviewer2');
INSERT INTO sys_user_role(user_id,role_id)
 SELECT 43,2 FROM sys_user WHERE user_id=43 AND login_name='reviewer2'
 AND NOT EXISTS (SELECT 1 FROM sys_user_role WHERE user_id=43 AND role_id=2);

-- Same role, different department for the negative test.
INSERT INTO sys_user(user_id,dept_id,login_name,user_name,user_type,password,salt)
 SELECT 44,102,'outside','Local Other Dept','00',MD5(CONCAT('outside','BocitDemo8!','local44')),'local44'
 WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE user_id=44 OR login_name='outside');
INSERT INTO sys_user_role(user_id,role_id)
 SELECT 44,2 FROM sys_user WHERE user_id=44 AND login_name='outside'
 AND NOT EXISTS (SELECT 1 FROM sys_user_role WHERE user_id=44 AND role_id=2);

-- Local transfer example. Only the dedicated checker has the additional developer role.
START TRANSACTION;
INSERT INTO sys_role(role_id,role_name,role_key,role_sort,data_scope,status,del_flag)
 SELECT 46,'本地转派示例','developer',5,'1','0','0'
 WHERE NOT EXISTS (SELECT 1 FROM sys_role WHERE role_id=46 OR role_key='developer');
INSERT INTO sys_user(user_id,dept_id,login_name,user_name,user_type,password,salt)
 SELECT 46,101,'dispatcher','Local Dispatcher','00',MD5(CONCAT('dispatcher','BocitDemo8!','local46')),'local46'
 WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE user_id=46 OR login_name='dispatcher');
INSERT INTO sys_user_role(user_id,role_id)
 SELECT u.user_id,r.role_id FROM sys_user u CROSS JOIN sys_role r
 WHERE u.user_id=46 AND u.login_name='dispatcher' AND u.user_name='Local Dispatcher'
 AND ((r.role_id=2 AND r.role_key='checker') OR
      (r.role_id=46 AND r.role_key='developer' AND r.role_name='本地转派示例'))
 AND NOT EXISTS (SELECT 1 FROM sys_user_role ur WHERE ur.user_id=u.user_id AND ur.role_id=r.role_id);
COMMIT;
