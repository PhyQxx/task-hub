-- Test-only H2 fixture: preserve this schema transition for fail-closed coverage.
-- Apply once after ai_model_provider_v2.sql. Keep current provider defaults.
ALTER TABLE ai_model_config ADD COLUMN api_endpoint VARCHAR(500) NULL;
ALTER TABLE ai_model_config ADD COLUMN encrypted_api_key VARCHAR(1024) NULL;
ALTER TABLE ai_model_config ADD COLUMN thinking_mode VARCHAR(16) NOT NULL DEFAULT 'disabled';
