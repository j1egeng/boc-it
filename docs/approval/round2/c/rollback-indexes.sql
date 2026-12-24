-- Batch C DDL Rollback Script (MySQL 8, bocit_local).
-- Safely removes ONLY the two Batch C indexes on bdap_app and restores Phase 2 ix_app_pending.
-- Does NOT modify, truncate, or drop any table data or ix_comment_review.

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

ANALYZE TABLE bdap_app;
