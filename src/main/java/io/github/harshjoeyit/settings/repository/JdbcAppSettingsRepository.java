package io.github.harshjoeyit.settings.repository;

import io.github.harshjoeyit.settings.model.AppSetting;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Slf4j
@Repository
@ConditionalOnProperty(name = "app.persistence", havingValue = "sqlite", matchIfMissing = true)
public class JdbcAppSettingsRepository implements AppSettingsRepository {

    private final JdbcClient jdbcClient;

    private static final RowMapper<AppSetting> ROW_MAPPER = (rs, rowNum) -> {
        String createdAtStr = rs.getString("created_at");
        String updatedAtStr = rs.getString("updated_at");
        LocalDateTime createdAt = createdAtStr != null ? LocalDateTime.parse(createdAtStr) : LocalDateTime.now();
        LocalDateTime updatedAt = updatedAtStr != null ? LocalDateTime.parse(updatedAtStr) : LocalDateTime.now();

        return new AppSetting(
                rs.getString("setting_key"),
                rs.getString("setting_value"),
                rs.getString("description"),
                createdAt,
                updatedAt
        );
    };

    public JdbcAppSettingsRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public Optional<AppSetting> findByKey(String settingKey) {
        if (settingKey == null || settingKey.isBlank()) {
            return Optional.empty();
        }
        return jdbcClient.sql("SELECT * FROM app_settings WHERE setting_key = :settingKey")
                .param("settingKey", settingKey.trim())
                .query(ROW_MAPPER)
                .optional();
    }

    @Override
    public List<AppSetting> findAll() {
        return jdbcClient.sql("SELECT * FROM app_settings ORDER BY setting_key ASC")
                .query(ROW_MAPPER)
                .list();
    }

    @Override
    public AppSetting save(AppSetting setting) {
        if (setting == null || setting.settingKey() == null || setting.settingKey().isBlank()) {
            throw new IllegalArgumentException("Setting key must not be blank");
        }

        String key = setting.settingKey().trim();
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime createdAt = setting.createdAt() != null ? setting.createdAt() : now;
        LocalDateTime updatedAt = setting.updatedAt() != null ? setting.updatedAt() : now;

        String sql = """
                INSERT INTO app_settings (setting_key, setting_value, description, created_at, updated_at)
                VALUES (:settingKey, :settingValue, :description, :createdAt, :updatedAt)
                ON CONFLICT(setting_key) DO UPDATE SET
                    setting_value = excluded.setting_value,
                    description = COALESCE(excluded.description, app_settings.description),
                    updated_at = excluded.updated_at
                """;

        jdbcClient.sql(sql)
                .param("settingKey", key)
                .param("settingValue", setting.settingValue())
                .param("description", setting.description())
                .param("createdAt", createdAt.toString())
                .param("updatedAt", updatedAt.toString())
                .update();

        log.debug("Saved app setting: {}", key);
        return new AppSetting(key, setting.settingValue(), setting.description(), createdAt, updatedAt);
    }

    @Override
    public void deleteByKey(String settingKey) {
        if (settingKey == null || settingKey.isBlank()) {
            return;
        }
        jdbcClient.sql("DELETE FROM app_settings WHERE setting_key = :settingKey")
                .param("settingKey", settingKey.trim())
                .update();
        log.debug("Deleted app setting: {}", settingKey);
    }

    @Override
    public boolean existsByKey(String settingKey) {
        if (settingKey == null || settingKey.isBlank()) {
            return false;
        }
        Integer count = jdbcClient.sql("SELECT COUNT(*) FROM app_settings WHERE setting_key = :settingKey")
                .param("settingKey", settingKey.trim())
                .query(Integer.class)
                .single();
        return count != null && count > 0;
    }
}
