-- MySQL 8, local profile only. Install once through run.ensure_task_indexes.
CREATE INDEX ix_app_pending ON bdap_app (assign_group, assignee, owner, submitted_time, id, app_created_by);
CREATE INDEX ix_comment_review ON bdap_comment (assign_group, action_event, assignee, app_id);
