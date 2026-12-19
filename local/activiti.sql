-- One-time migration of the isolated demo schema. Keep pre-existing demo records.
START TRANSACTION;
INSERT INTO sys_role(role_id,role_name,role_key,role_sort,data_scope,status,del_flag) VALUES
(41,'主管','lead',3,'1','0','0'),(42,'运维执行人','opwt_maker',4,'1','0','0');
INSERT INTO sys_user(user_id,dept_id,login_name,user_name,user_type,password,salt) VALUES
(41,101,'lead','Local Lead','00',MD5(CONCAT('lead','BocitDemo8!','local41')),'local41'),
(42,101,'operator','Local Operator','00',MD5(CONCAT('operator','BocitDemo8!','local42')),'local42');
INSERT INTO sys_user_role VALUES (41,41),(42,42);
INSERT INTO sys_role_menu(role_id,menu_id)
 SELECT r.role_id,m.menu_id FROM sys_role r CROSS JOIN sys_menu m
 WHERE r.role_id IN (41,42) AND m.menu_id IN (4000,4002,4003,4004);

UPDATE bdap_business SET wf_model_id='it-COMMON',description='申请 → 审批 → 完成' WHERE id=1 AND wf_model_id='local-review';
UPDATE bdap_form SET name='IT 业务申请',description='个人复习环境 · 请使用虚构信息' WHERE id=1;
INSERT INTO bdap_business(id,biz_name,form_id,wf_model_id,description,decl_disable) VALUES
(2,'运维申请',1,'it-OPERATION','申请 → 审批 → 执行 → 完成',1),
(3,'多级运维申请',1,'it-OPERATION-PLUS','申请 → 主管 → 经理 → 执行 → 完成',1);
INSERT INTO sys_dict_data(dict_sort,dict_label,dict_value,dict_type,list_class) VALUES
(2,'运维申请','运维申请','bdap_bizName','primary'),(3,'多级运维申请','多级运维申请','bdap_bizName','primary');
UPDATE bdap_form_sec SET perms='checker:ITD:usertask2' WHERE id=12;
INSERT INTO bdap_form_sec(id,form_id,title,sequence,perms,status) VALUES
(13,1,'主管审批',3,'lead:ITD:usertask2','0'),
(14,1,'经理审批',4,'checker:ITD:usertask3','0'),
(15,1,'运维执行',5,'opwt_maker:ITD:opwttask','0');
INSERT INTO bdap_form_qn(id,form_id,form_sec_id,title,type,sequence,length,is_required,status,is_amendable) VALUES
(4,1,13,'主管意见','textarea',4,500,'N','0','N'),
(5,1,14,'经理意见','textarea',5,500,'N','0','N'),
(6,1,15,'执行结果或退回原因','textarea',6,500,'N','0','N');
COMMIT;
