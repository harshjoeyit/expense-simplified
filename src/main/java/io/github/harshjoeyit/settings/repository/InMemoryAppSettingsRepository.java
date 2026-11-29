package io.github.harshjoeyit.settings.repository;

import io.github.harshjoeyit.settings.model.AppSetting;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Repository
@ConditionalOnProperty(name = "app.persistence", havingValue = "in-memory")
public class InMemoryAppSettingsRepository implements AppSettingsRepository {

    private final Map<String, AppSetting> settings = new ConcurrentHashMap<>();

    @Override
    public Optional<AppSetting> findByKey(String settingKey) {
        if (settingKey == null || settingKey.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(settings.get(settingKey.trim()));
    }

    @Override
    public List<AppSetting> findAll() {
        return settings.values().stream()
                .sorted(Comparator.comparing(AppSetting::settingKey))
                .toList();
    }

    @Override
    public AppSetting save(AppSetting setting) {
        if (setting == null || setting.settingKey() == null || setting.settingKey().isBlank()) {
            throw new IllegalArgumentException("Setting key must not be blank");
        }

        String key = setting.settingKey().trim();
        LocalDateTime now = LocalDateTime.now();
        AppSetting existing = settings.get(key);

        LocalDateTime createdAt = existing != null && existing.createdAt() != null
                ? existing.createdAt()
                : (setting.createdAt() != null ? setting.createdAt() : now);
        LocalDateTime updatedAt = setting.updatedAt() != null ? setting.updatedAt() : now;
        String description = setting.description() != null
                ? setting.description()
                : (existing != null ? existing.description() : null);

        AppSetting toStore = new AppSetting(
                key,
                setting.settingValue(),
                description,
                createdAt,
                updatedAt
        );

        settings.put(key, toStore);
        return toStore;
    }

    @Override
    public void deleteByKey(String settingKey) {
        if (settingKey != null) {
            settings.remove(settingKey.trim());
        }
    }

    @Override
    public boolean existsByKey(String settingKey) {
        if (settingKey == null || settingKey.isBlank()) {
            return false;
        }
        return settings.containsKey(settingKey.trim());
    }
}
