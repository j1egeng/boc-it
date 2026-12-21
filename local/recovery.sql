-- Durable operation intent. A unique non-null blocked_app prevents a second writer
-- from overtaking an ambiguous engine outcome, including during manual review.
CREATE TABLE IF NOT EXISTS bdap_recovery (
 request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
 actor_id BIGINT NOT NULL,
 app_id INT, blocked_app INT UNIQUE,
 execution_id VARCHAR(100), task_id VARCHAR(100),
 state VARCHAR(16) NOT NULL,
 attempts INT NOT NULL DEFAULT 0, retries INT NOT NULL DEFAULT 0,
 due_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 payload LONGTEXT, last_error VARCHAR(100), resolution VARCHAR(32),
 updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
 INDEX ix_recovery_due(state,due_at)
) ENGINE=InnoDB;
CREATE TABLE IF NOT EXISTS bdap_recovery_event (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 attempt INT NOT NULL, event_type VARCHAR(64) NOT NULL, created_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),
 INDEX ix_recovery_history(request_id,id)
) ENGINE=InnoDB;
