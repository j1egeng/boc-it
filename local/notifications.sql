-- Local MySQL. One card per concrete task and recipient, even after a release/reclaim.
CREATE TABLE IF NOT EXISTS bdap_inbox (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 app_id INT NOT NULL, task_id VARCHAR(100) NOT NULL, recipient BIGINT NOT NULL,
 app_version INT NOT NULL, kind VARCHAR(16) NOT NULL,
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 due_at DATETIME(3), next_at DATETIME(3), alerted_at DATETIME(3),
 read_at DATETIME(3), retired_at DATETIME(3),
 failures INT NOT NULL DEFAULT 0, last_error VARCHAR(100),
 UNIQUE KEY uq_inbox_delivery(app_id,task_id,recipient),
 INDEX ix_inbox_user(recipient,retired_at,read_at),
 INDEX ix_inbox_due(retired_at,next_at)
) ENGINE=InnoDB;

INSERT INTO sys_job(job_name,job_group,method_name,cron_expression,misfire_policy,concurrent,status,create_by,create_time,remark)
 SELECT 'approvalReminder','BDAP','scan','0 * * * * ?','3','1','0','local',NOW(),'审批超时催办'
 WHERE NOT EXISTS (SELECT 1 FROM sys_job WHERE job_name='approvalReminder' AND method_name='scan');
