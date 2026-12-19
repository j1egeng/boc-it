-- Only imported into a fresh bocit_local database. All accounts and data are fictional.
DELETE FROM sys_job;
UPDATE sys_dept SET dept_name='ITD' WHERE dept_id=101;
UPDATE sys_user SET login_name='reviewer', user_name='Local Reviewer' WHERE user_id=2;
UPDATE sys_user SET user_name='Local Applicant' WHERE user_id=1;
UPDATE sys_user SET dept_id=101, user_type='00', email='', phonenumber='',
 password=MD5(CONCAT(login_name,'BocitDemo8!',salt)) WHERE user_id IN (1,2);
UPDATE sys_role SET role_name='审批人',role_key='checker' WHERE role_id=2;
DELETE FROM sys_role_menu WHERE role_id=2;
INSERT INTO sys_menu(menu_id,menu_name,parent_id,order_num,url,menu_type,perms,icon) VALUES
 (4000,'业务审批（本地演示）',0,0,'#','M','','fa fa-tasks'),
 (4001,'我的申请',4000,1,'/bdap/bdapApp','C','bdap:bdapApp:view','#'),
 (4002,'待办审批',4000,2,'/bdap/bdapApp/pending','C','bdap:bdapApp:view','#'),
 (4003,'正在处理',4000,3,'/bdap/bdapApp/processing','C','bdap:bdapApp:view','#'),
 (4004,'已办审批',4000,4,'/bdap/bdapApp/processed','C','bdap:bdapApp:view','#');
INSERT INTO sys_role_menu VALUES(2,4000),(2,4002),(2,4003),(2,4004);
INSERT INTO sys_dict_data(dict_sort,dict_label,dict_value,dict_type,list_class) VALUES
 (1,'审批中','p','bdap_status','warning'),(2,'已驳回','r','bdap_status','danger'),
 (3,'已完成','c','bdap_status','primary'),(4,'已关闭','x','bdap_status','default'),
 (5,'已退回','rt','bdap_status','info'),(1,'IT 服务申请','IT 服务申请','bdap_bizName','primary');

CREATE TABLE bdap_app (
 id INT AUTO_INCREMENT PRIMARY KEY, version INT, biz_id INT, workflow_id VARCHAR(100),
 execution_id VARCHAR(100) UNIQUE, ref_no VARCHAR(100) UNIQUE, assignee_id BIGINT, status VARCHAR(8),
 submitted_time DATETIME, submitted_dep BIGINT, finished_time DATETIME, finished_dep VARCHAR(100),
 task VARCHAR(100), app_created_by BIGINT, app_created_time DATETIME, app_updated_by BIGINT,
 app_updated_time DATETIME, assignee VARCHAR(100), assign_group VARCHAR(100), owner VARCHAR(100), contacted_with VARCHAR(100)
);
CREATE PROCEDURE generateRefNo(OUT refNo VARCHAR(100)) SET refNo=CONCAT('LOCAL-',UUID_SHORT());
CREATE TABLE bdap_comment (
 id INT AUTO_INCREMENT PRIMARY KEY, version INT, app_id INT, action_type VARCHAR(20), action_event VARCHAR(50),
 remarks TEXT, created_by BIGINT, created_time DATETIME, updated_by BIGINT, updated_time DATETIME,
 assignee VARCHAR(100), assign_group VARCHAR(100)
);
CREATE TABLE bdap_business (
 id INT AUTO_INCREMENT PRIMARY KEY, version INT DEFAULT 1, biz_name VARCHAR(100), form_id BIGINT,
 wf_model_id VARCHAR(100), created_by BIGINT DEFAULT 1, created_time DATETIME DEFAULT CURRENT_TIMESTAMP,
 updated_by BIGINT, updated_time DATETIME, description TEXT, decl_disable BOOLEAN
);
CREATE TABLE bdap_form (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, version INT DEFAULT 1, name VARCHAR(128), description TEXT, status VARCHAR(8),
 javascript TEXT, created_by BIGINT DEFAULT 1, created_time DATETIME DEFAULT CURRENT_TIMESTAMP, updated_by BIGINT, updated_time DATETIME
);
CREATE TABLE bdap_form_sec (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, version INT DEFAULT 1, form_id BIGINT, title VARCHAR(128), sequence INT,
 perms VARCHAR(128), status VARCHAR(8), created_by BIGINT DEFAULT 1, created_time DATETIME DEFAULT CURRENT_TIMESTAMP,
 updated_by BIGINT, updated_time DATETIME
);
CREATE TABLE bdap_form_qn (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, version INT DEFAULT 1, form_id BIGINT, form_sec_id BIGINT, title VARCHAR(128),
 type VARCHAR(32), sequence INT, options TEXT, text_content TEXT, length INT, is_required CHAR(1), status VARCHAR(8),
 created_by BIGINT DEFAULT 1, created_time DATETIME DEFAULT CURRENT_TIMESTAMP, updated_by BIGINT, updated_time DATETIME, is_amendable CHAR(1)
);
CREATE TABLE bdap_form_qn_ans (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, version INT, form_id BIGINT, form_qn_id BIGINT, app_id INT,
 ans_value TEXT, created_by BIGINT, created_time DATETIME, updated_by BIGINT, updated_time DATETIME
);
CREATE TABLE bdap_attachment (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, version INT, form_qn_ans_id BIGINT, app_id INT, file_name TEXT, file_path TEXT,
 file_size BIGINT, created_by BIGINT, created_time DATETIME, updated_by BIGINT, updated_time DATETIME
);
INSERT INTO bdap_business(id,biz_name,form_id,wf_model_id,description,decl_disable)
 VALUES(1,'IT 服务申请',1,'local-review','本地模拟审批，请只填写虚构数据。',1);
INSERT INTO bdap_form(id,name,description,status,javascript) VALUES(1,'IT 服务申请','本地演示 · 单级审批','0','');
INSERT INTO bdap_form_sec(id,form_id,title,sequence,perms,status)
 VALUES(11,1,'申请信息',1,NULL,'0'),(12,1,'审批意见',2,'checker:ITD:review','0');
INSERT INTO bdap_form_qn(id,form_id,form_sec_id,title,type,sequence,length,is_required,status,is_amendable)
 VALUES(1,1,11,'申请事项','text',1,80,'Y','0','Y'),(2,1,11,'申请原因','textarea',2,500,'Y','0','Y'),
 (3,1,12,'处理意见','textarea',3,500,'N','0','N');
