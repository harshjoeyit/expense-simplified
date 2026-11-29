CREATE TABLE IF NOT EXISTS app_settings (
    setting_key   TEXT PRIMARY KEY,
    setting_value TEXT,
    description   TEXT,
    created_at    TEXT NOT NULL,
    updated_at    TEXT NOT NULL
);

INSERT INTO app_settings (setting_key, setting_value, description, created_at, updated_at) VALUES
    ('default_export_dir', NULL, 'Default directory path for exported CSV files', strftime('%Y-%m-%dT%H:%M:%f', 'now', 'localtime'), strftime('%Y-%m-%dT%H:%M:%f', 'now', 'localtime')),
    ('default_export_profile', 'default', 'Default export profile when --profile is omitted', strftime('%Y-%m-%dT%H:%M:%f', 'now', 'localtime'), strftime('%Y-%m-%dT%H:%M:%f', 'now', 'localtime')),
    ('currency_symbol', '₹', 'Currency symbol displayed in tables and prompts', strftime('%Y-%m-%dT%H:%M:%f', 'now', 'localtime'), strftime('%Y-%m-%dT%H:%M:%f', 'now', 'localtime')),
    ('currency_code', 'INR', 'Standard 3-letter currency code (e.g. INR, USD, EUR)', strftime('%Y-%m-%dT%H:%M:%f', 'now', 'localtime'), strftime('%Y-%m-%dT%H:%M:%f', 'now', 'localtime')),
    ('statements_list_limit', '3', 'Default number of statements shown by statements command', strftime('%Y-%m-%dT%H:%M:%f', 'now', 'localtime'), strftime('%Y-%m-%dT%H:%M:%f', 'now', 'localtime'))
ON CONFLICT(setting_key) DO NOTHING;
