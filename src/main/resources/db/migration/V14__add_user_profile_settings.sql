INSERT INTO app_settings (setting_key, setting_value, description, created_at, updated_at) VALUES
    ('user_name', NULL, 'Your name as per bank records (used to personalize prompts and unlock bank statement PDFs)', strftime('%Y-%m-%dT%H:%M:%f', 'now', 'localtime'), strftime('%Y-%m-%dT%H:%M:%f', 'now', 'localtime')),
    ('user_dob', NULL, 'Your date of birth (DD-MM-YYYY, required only to unlock bank statement PDFs)', strftime('%Y-%m-%dT%H:%M:%f', 'now', 'localtime'), strftime('%Y-%m-%dT%H:%M:%f', 'now', 'localtime'))
ON CONFLICT(setting_key) DO NOTHING;
