package io.github.harshjoeyit.settings.service;

import io.github.harshjoeyit.settings.model.AppSetting;
import io.github.harshjoeyit.settings.model.AppSettingKey;
import io.github.harshjoeyit.settings.repository.AppSettingsRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Slf4j
@Service
public class SettingsService {

    private final AppSettingsRepository appSettingsRepository;

    public SettingsService(AppSettingsRepository appSettingsRepository) {
        this.appSettingsRepository = appSettingsRepository;
    }

    public Optional<String> getSetting(AppSettingKey settingKey) {
        if (settingKey == null) {
            return Optional.empty();
        }
        Optional<AppSetting> setting = appSettingsRepository.findByKey(settingKey.getKey());
        if (setting.isPresent() && setting.get().settingValue() != null && !setting.get().settingValue().isBlank()) {
            return Optional.of(setting.get().settingValue());
        }
        return Optional.ofNullable(settingKey.getDefaultValue());
    }

    public Optional<String> getSetting(String keyStr) {
        if (keyStr == null || keyStr.isBlank()) {
            return Optional.empty();
        }
        Optional<AppSettingKey> knownKey = AppSettingKey.fromKey(keyStr);
        if (knownKey.isPresent()) {
            return getSetting(knownKey.get());
        }
        return appSettingsRepository.findByKey(keyStr.trim()).map(AppSetting::settingValue);
    }

    public void setSetting(String keyStr, String value) {
        if (keyStr == null || keyStr.isBlank()) {
            throw new IllegalArgumentException("Setting key must not be blank");
        }
        AppSettingKey knownKey = AppSettingKey.fromKey(keyStr)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Unknown setting: '" + keyStr + "'. Available settings: " + AppSettingKey.allKeys()));

        setSetting(knownKey, value);
    }

    public void setSetting(AppSettingKey settingKey, String value) {
        if (settingKey == null) {
            throw new IllegalArgumentException("Setting key must not be null");
        }
        settingKey.validate(value);

        String trimmedVal = value != null ? value.trim() : null;
        LocalDateTime now = LocalDateTime.now();

        AppSetting setting = AppSetting.builder()
                .settingKey(settingKey.getKey())
                .settingValue(trimmedVal)
                .description(settingKey.getDescription())
                .createdAt(now)
                .updatedAt(now)
                .build();

        appSettingsRepository.save(setting);
        log.info("Saved setting '{}' = '{}'", settingKey.getKey(), trimmedVal);
    }

    public List<AppSetting> getAllSettings() {
        List<AppSetting> persisted = appSettingsRepository.findAll();
        // If repository already has rows, return them
        if (!persisted.isEmpty()) {
            return persisted;
        }

        // Fallback for empty repository: construct default view from AppSettingKey
        List<AppSetting> defaults = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();
        for (AppSettingKey key : AppSettingKey.values()) {
            defaults.add(new AppSetting(
                    key.getKey(),
                    key.getDefaultValue(),
                    key.getDescription(),
                    now,
                    now
            ));
        }
        return defaults;
    }

    public boolean hasSetting(String key) {
        if (key == null || key.isBlank()) {
            return false;
        }
        return appSettingsRepository.existsByKey(key.trim());
    }

    public Optional<AppSetting> getAppSetting(String key) {
        if (key == null || key.isBlank()) {
            return Optional.empty();
        }
        return appSettingsRepository.findByKey(key.trim());
    }

    public void deleteSetting(String key) {
        if (key == null || key.isBlank()) {
            return;
        }
        appSettingsRepository.deleteByKey(key.trim());
    }
}
