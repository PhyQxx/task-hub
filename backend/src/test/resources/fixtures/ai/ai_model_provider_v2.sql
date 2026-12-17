-- Test-only H2 fixture: preserve this schema transition for fail-closed coverage.
-- Apply once after ai_model_config_v1.sql. Existing destinations remain DeepSeek.
ALTER TABLE ai_model_config ADD COLUMN provider VARCHAR(16) NOT NULL DEFAULT 'deepseek';
