INSERT INTO app_settings (setting_key, setting_value, description, created_at, updated_at) VALUES
    ('onboarding_completed', 'false', 'Whether initial user onboarding setup has been completed (true/false)', strftime('%Y-%m-%dT%H:%M:%f', 'now', 'localtime'), strftime('%Y-%m-%dT%H:%M:%f', 'now', 'localtime'))
ON CONFLICT(setting_key) DO NOTHING;
