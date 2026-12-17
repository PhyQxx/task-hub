-- Test-only H2 fixture: preserve this schema transition for fail-closed coverage.
CREATE TABLE IF NOT EXISTS ai_model_config (
    id INTEGER NOT NULL PRIMARY KEY,
    version BIGINT NOT NULL,
    model_name VARCHAR(80) NOT NULL,
    enabled BOOLEAN NOT NULL,
    scenes VARCHAR(120) NOT NULL,
    projects VARCHAR(2048) NOT NULL
);
INSERT INTO ai_model_config(id, version, model_name, enabled, scenes, projects)
SELECT 1, 0, '', FALSE, '', '' WHERE NOT EXISTS (SELECT 1 FROM ai_model_config WHERE id=1);
