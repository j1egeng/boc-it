-- Batch C DDL Rollback Script (MySQL 8, bocit_local).
-- Safely restores Phase 2 ix_app_pending FIRST, then removes ONLY the two Batch C indexes on bdap_app,
-- and persists mode='baseline' in bdap_index_policy so subsequent local/run.py restarts preserve the rollback.
-- Does NOT modify, truncate, or drop any table data or ix_comment_review.

SET @restore_pending = (
    SELECT IF(
        NOT EXISTS(
            SELECT 1 FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'bdap_app' AND INDEX_NAME = 'ix_app_pending'
        ),
        'CREATE INDEX ix_app_pending ON bdap_app (assign_group, assignee, owner, submitted_time, id, app_created_by)',
        'SELECT 1'
    )
);
PREPARE stmt FROM @restore_pending; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @drop_pending_c = (
    SELECT IF(
        EXISTS(
            SELECT 1 FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'bdap_app' AND INDEX_NAME = 'ix_app_pending_c'
        ),
        'DROP INDEX ix_app_pending_c ON bdap_app',
        'SELECT 1'
    )
);
PREPARE stmt FROM @drop_pending_c; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @drop_processing_c = (
    SELECT IF(
        EXISTS(
            SELECT 1 FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'bdap_app' AND INDEX_NAME = 'ix_app_processing_c'
        ),
        'DROP INDEX ix_app_processing_c ON bdap_app',
        'SELECT 1'
    )
);
PREPARE stmt FROM @drop_processing_c; EXECUTE stmt; DEALLOCATE PREPARE stmt;

CREATE TABLE IF NOT EXISTS bdap_index_policy (
    policy_key VARCHAR(32) NOT NULL PRIMARY KEY,
    mode VARCHAR(32) NOT NULL,
    updated_at DATETIME NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO bdap_index_policy(policy_key, mode, updated_at)
VALUES ('task_list', 'baseline', NOW())
ON DUPLICATE KEY UPDATE mode = VALUES(mode), updated_at = VALUES(updated_at);

ANALYZE TABLE bdap_app;
