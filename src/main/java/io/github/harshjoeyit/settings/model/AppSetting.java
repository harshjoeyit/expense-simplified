package io.github.harshjoeyit.settings.model;

import lombok.Builder;

import java.time.LocalDateTime;
import java.util.Objects;

@Builder
public record AppSetting(
        String settingKey,
        String settingValue,
        String description,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
    public AppSetting {
        Objects.requireNonNull(settingKey, "settingKey must not be null");
    }

    public static AppSetting of(String settingKey, String settingValue) {
        return of(settingKey, settingValue, null);
    }

    public static AppSetting of(String settingKey, String settingValue, String description) {
        LocalDateTime now = LocalDateTime.now();
        return new AppSetting(settingKey, settingValue, description, now, now);
    }

    public String getSettingKey() {
        return settingKey;
    }

    public String getSettingValue() {
        return settingValue;
    }

    public String getDescription() {
        return description;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }
}
