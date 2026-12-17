-- Test-only H2 fixture for durable schedule receipts; not a production migration.
CREATE TABLE IF NOT EXISTS ai_schedule_receipts (
  preview_id VARCHAR(64) PRIMARY KEY,
  actor_id VARCHAR(64) NOT NULL,
  project_id VARCHAR(64) NOT NULL,
  task_ids VARCHAR(1500) NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
