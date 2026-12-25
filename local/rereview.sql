-- Batch D: Re-review guard for execution-returned resubmissions (MySQL 8, local profile).
-- Idempotent migration: creates field review rules, approved snapshots, resubmit audit trail,
-- and supporting app_id lookup indexes on bdap_form_qn_ans and bdap_attachment.

CREATE TABLE IF NOT EXISTS bdap_field_review_rule (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    biz_id INT NOT NULL,
    form_id BIGINT NOT NULL,
    form_version INT NOT NULL DEFAULT 1,
    form_qn_id BIGINT NOT NULL,
    impact_level VARCHAR(16) NOT NULL,
    category VARCHAR(32) NOT NULL,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_field_review_rule (biz_id, form_id, form_version, form_qn_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS bdap_approved_snapshot (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    app_id INT NOT NULL,
    snapshot_no INT NOT NULL,
    biz_id INT NOT NULL,
    form_id BIGINT NOT NULL,
    form_version INT NOT NULL,
    approved_by BIGINT NOT NULL,
    approved_task VARCHAR(64) NOT NULL,
    approved_task_id VARCHAR(100) NOT NULL,
    request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    answers_json MEDIUMTEXT NOT NULL,
    attachments_json MEDIUMTEXT NOT NULL,
    snapshot_digest VARCHAR(64) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_app_snapshot_no (app_id, snapshot_no),
    UNIQUE KEY uk_snapshot_request (request_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS bdap_resubmit_audit (
    request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
    app_id INT NOT NULL,
    snapshot_no INT NULL,
    route_decision VARCHAR(16) NOT NULL,
    engine_check VARCHAR(8) NOT NULL,
    reasons_json TEXT NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    KEY ix_resubmit_audit_app (app_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Upgrade cleanup: drop legacy redundant ix_snapshot_app_latest if present from earlier Batch D commits.
SET @idx_dup = (SELECT COUNT(*) FROM information_schema.statistics
                WHERE table_schema = DATABASE() AND table_name = 'bdap_approved_snapshot' AND index_name = 'ix_snapshot_app_latest');
SET @sql_dup = IF(@idx_dup > 0, 'DROP INDEX ix_snapshot_app_latest ON bdap_approved_snapshot', 'SELECT 1');
PREPARE stmt_dup FROM @sql_dup;
EXECUTE stmt_dup;
DEALLOCATE PREPARE stmt_dup;

-- Upgrade alignment: normalize legacy varchar request_id columns to CHAR(36) ascii_bin if present.
SET @col_snap_req = (SELECT DATA_TYPE FROM information_schema.columns
                     WHERE table_schema = DATABASE() AND table_name = 'bdap_approved_snapshot' AND column_name = 'request_id');
SET @sql_snap_req = IF(@col_snap_req <> 'char',
    'ALTER TABLE bdap_approved_snapshot MODIFY COLUMN request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL',
    'SELECT 1');
PREPARE stmt_snap_req FROM @sql_snap_req;
EXECUTE stmt_snap_req;
DEALLOCATE PREPARE stmt_snap_req;

SET @col_aud_req = (SELECT DATA_TYPE FROM information_schema.columns
                    WHERE table_schema = DATABASE() AND table_name = 'bdap_resubmit_audit' AND column_name = 'request_id');
SET @sql_aud_req = IF(@col_aud_req <> 'char',
    'ALTER TABLE bdap_resubmit_audit MODIFY COLUMN request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL',
    'SELECT 1');
PREPARE stmt_aud_req FROM @sql_aud_req;
EXECUTE stmt_aud_req;
DEALLOCATE PREPARE stmt_aud_req;

-- Supporting indexes for app-scoped answer & attachment lookups (eliminates full-table scans under row locks).
SET @idx_ans = (SELECT COUNT(*) FROM information_schema.statistics
                WHERE table_schema = DATABASE() AND table_name = 'bdap_form_qn_ans' AND index_name = 'ix_qn_ans_app_id');
SET @sql_ans = IF(@idx_ans = 0, 'CREATE INDEX ix_qn_ans_app_id ON bdap_form_qn_ans (app_id, id)', 'SELECT 1');
PREPARE stmt_ans FROM @sql_ans;
EXECUTE stmt_ans;
DEALLOCATE PREPARE stmt_ans;

SET @idx_att = (SELECT COUNT(*) FROM information_schema.statistics
                WHERE table_schema = DATABASE() AND table_name = 'bdap_attachment' AND index_name = 'ix_attachment_app_id');
SET @sql_att = IF(@idx_att = 0, 'CREATE INDEX ix_attachment_app_id ON bdap_attachment (app_id, id)', 'SELECT 1');
PREPARE stmt_att FROM @sql_att;
EXECUTE stmt_att;
DEALLOCATE PREPARE stmt_att;

-- Default form-level rules for form_id=1 (v1):
--   qn 1 (申请事项): CRITICAL scope field -> any change triggers re-review (usertask2)
--   qn 2 (申请原因): SUPPLEMENT explanatory field -> ordinary supplement allowed directly to opwttask
INSERT IGNORE INTO bdap_field_review_rule(biz_id, form_id, form_version, form_qn_id, impact_level, category)
VALUES
    (0, 1, 1, 1, 'CRITICAL', 'SCOPE'),
    (0, 1, 1, 2, 'SUPPLEMENT', 'EXPLANATION');
