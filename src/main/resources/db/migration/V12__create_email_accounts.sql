CREATE TABLE IF NOT EXISTS email_accounts (
    id              INTEGER PRIMARY KEY AUTOINCREMENT,
    name            TEXT NOT NULL UNIQUE,
    host            TEXT NOT NULL,
    port            INTEGER NOT NULL DEFAULT 993,
    ssl             INTEGER NOT NULL DEFAULT 1,
    username        TEXT NOT NULL,
    password        TEXT NOT NULL,
    platforms       TEXT NOT NULL,
    timeout_seconds INTEGER NOT NULL DEFAULT 15,
    folders         TEXT NOT NULL,
    enabled         INTEGER NOT NULL DEFAULT 1,
    created_at      TEXT NOT NULL,
    updated_at      TEXT NOT NULL
);

INSERT INTO app_settings (setting_key, setting_value, description, created_at, updated_at) VALUES
    ('email_enrichment_enabled', 'true', 'Enable email receipt enrichment during import and review (true/false)', strftime('%Y-%m-%dT%H:%M:%f', 'now', 'localtime'), strftime('%Y-%m-%dT%H:%M:%f', 'now', 'localtime'))
ON CONFLICT(setting_key) DO NOTHING;
