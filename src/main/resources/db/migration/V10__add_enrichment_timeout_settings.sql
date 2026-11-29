INSERT INTO app_settings (setting_key, setting_value, description, created_at, updated_at) VALUES
    ('enrichment_wait_timeout_seconds', '60', 'Initial timeout in seconds to wait for email enrichment during review (5-300s)', strftime('%Y-%m-%dT%H:%M:%f', 'now', 'localtime'), strftime('%Y-%m-%dT%H:%M:%f', 'now', 'localtime')),
    ('enrichment_wait_extension_seconds', '30', 'Additional seconds to wait if email enrichment exceeds initial timeout (5-120s)', strftime('%Y-%m-%dT%H:%M:%f', 'now', 'localtime'), strftime('%Y-%m-%dT%H:%M:%f', 'now', 'localtime'))
ON CONFLICT(setting_key) DO NOTHING;
