package io.github.harshjoeyit.settings.repository;

import io.github.harshjoeyit.settings.model.AppSetting;

import java.util.List;
import java.util.Optional;

public interface AppSettingsRepository {
    Optional<AppSetting> findByKey(String settingKey);
    List<AppSetting> findAll();
    AppSetting save(AppSetting setting);
    void deleteByKey(String settingKey);
    boolean existsByKey(String settingKey);
}
