-- Batch D DDL Rollback Script (MySQL 8, bocit_local).
-- Safely removes ONLY the three Batch D tables (resubmit audit, approved snapshots, field review rules).
-- Does NOT modify, truncate, or drop bdap_app, bdap_comment, bdap_form_qn_ans, bdap_attachment, or any existing indexes.

DROP TABLE IF EXISTS bdap_resubmit_audit;
DROP TABLE IF EXISTS bdap_approved_snapshot;
DROP TABLE IF EXISTS bdap_field_review_rule;
