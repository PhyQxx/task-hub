-- Task Hub: deploy manually to the application database before enabling task updates.
-- MySQL-compatible SQL; integration tests run the same statements against H2.
CREATE TABLE IF NOT EXISTS ai_task_update_drafts (
  draft_id VARCHAR(36) PRIMARY KEY,
  project_id VARCHAR(64) NOT NULL,
  actor_id VARCHAR(64) NOT NULL,
  task_id VARCHAR(64) NOT NULL,
  task_fingerprint CHAR(64) NOT NULL,
  expires_at TIMESTAMP NOT NULL,
  changes_json TEXT NOT NULL,
  receipt_json TEXT NULL,
  INDEX ix_ai_task_update_expiry (expires_at)
);
