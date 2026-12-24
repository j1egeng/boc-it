-- Batch C query indexes (MySQL 8, local profile only).
-- Installed via run.ensure_query_indexes_c on bocit_local without modifying Phase 2 task_indexes.sql.
CREATE INDEX ix_app_pending_c ON bdap_app (assign_group, status, owner, assignee, submitted_time, id, app_created_by);
CREATE INDEX ix_app_processing_c ON bdap_app (owner_id, status, assign_group, submitted_time, id, assignee);
