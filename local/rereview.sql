-- Batch D: Re-review guard for execution-returned resubmissions (MySQL 8, local profile).
-- Idempotent migration: creates field review rules, approved snapshots, and resubmit audit trail.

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
    request_id VARCHAR(64) NOT NULL,
    answers_json MEDIUMTEXT NOT NULL,
    attachments_json MEDIUMTEXT NOT NULL,
    snapshot_digest VARCHAR(64) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_app_snapshot_no (app_id, snapshot_no),
    UNIQUE KEY uk_snapshot_request (request_id),
    KEY ix_snapshot_app_latest (app_id, snapshot_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS bdap_resubmit_audit (
    request_id VARCHAR(64) NOT NULL PRIMARY KEY,
    app_id INT NOT NULL,
    snapshot_no INT NULL,
    route_decision VARCHAR(16) NOT NULL,
    engine_check VARCHAR(8) NOT NULL,
    reasons_json TEXT NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    KEY ix_resubmit_audit_app (app_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Default form-level rules for form_id=1 (v1):
--   qn 1 (申请事项): CRITICAL scope field -> any change triggers re-review (usertask2)
--   qn 2 (申请原因): SUPPLEMENT explanatory field -> ordinary supplement allowed directly to opwttask
INSERT IGNORE INTO bdap_field_review_rule(biz_id, form_id, form_version, form_qn_id, impact_level, category)
VALUES
    (0, 1, 1, 1, 'CRITICAL', 'SCOPE'),
    (0, 1, 1, 2, 'SUPPLEMENT', 'EXPLANATION');
