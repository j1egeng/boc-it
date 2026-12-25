-- Batch D DDL Rollback Script (Rework R2, MySQL 8, bocit_local).
-- Safely removes ONLY the three Batch D tables and the two Batch D supporting indexes
-- (ix_qn_ans_app_id on bdap_form_qn_ans, ix_attachment_app_id on bdap_attachment).
-- Does NOT modify, truncate, or drop rows in bdap_app, bdap_comment, bdap_form_qn_ans, bdap_attachment,
-- or any pre-existing / Batch C indexes (ix_comment_review, ix_app_pending_c, ix_app_processing_c).
-- NOTE: Dropping Batch D tables permanently deletes historical snapshots, resubmit audits, and custom rules;
-- back up those tables before running if historical audit retention is required.

DROP TABLE IF EXISTS bdap_resubmit_audit;
DROP TABLE IF EXISTS bdap_approved_snapshot;
DROP TABLE IF EXISTS bdap_field_review_rule;

SET @idx_ans = (SELECT COUNT(*) FROM information_schema.statistics
                WHERE table_schema = DATABASE() AND table_name = 'bdap_form_qn_ans' AND index_name = 'ix_qn_ans_app_id');
SET @sql_ans = IF(@idx_ans > 0, 'DROP INDEX ix_qn_ans_app_id ON bdap_form_qn_ans', 'SELECT 1');
PREPARE stmt_ans FROM @sql_ans;
EXECUTE stmt_ans;
DEALLOCATE PREPARE stmt_ans;

SET @idx_att = (SELECT COUNT(*) FROM information_schema.statistics
                WHERE table_schema = DATABASE() AND table_name = 'bdap_attachment' AND index_name = 'ix_attachment_app_id');
SET @sql_att = IF(@idx_att > 0, 'DROP INDEX ix_attachment_app_id ON bdap_attachment', 'SELECT 1');
PREPARE stmt_att FROM @sql_att;
EXECUTE stmt_att;
DEALLOCATE PREPARE stmt_att;
