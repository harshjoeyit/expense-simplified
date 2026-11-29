package io.github.harshjoeyit.settings.repository;

import io.github.harshjoeyit.settings.model.AppSetting;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InMemoryAppSettingsRepositoryTest {

    private InMemoryAppSettingsRepository repository;

    @BeforeEach
    void setUp() {
        repository = new InMemoryAppSettingsRepository();
    }

    @Test
    void saveAndFindByKey_storesAndRetrievesSetting() {
        AppSetting setting = AppSetting.of("export.dir", "/path/to/export", "Export folder");
        repository.save(setting);

        Optional<AppSetting> found = repository.findByKey("export.dir");
        assertThat(found).isPresent();
        assertThat(found.get().settingKey()).isEqualTo("export.dir");
        assertThat(found.get().settingValue()).isEqualTo("/path/to/export");
        assertThat(found.get().description()).isEqualTo("Export folder");
        assertThat(found.get().createdAt()).isNotNull();
        assertThat(found.get().updatedAt()).isNotNull();
    }

    @Test
    void save_withExistingKey_updatesValueAndPreservesCreatedAt() {
        LocalDateTime originalTime = LocalDateTime.of(2026, 1, 1, 10, 0);
        AppSetting initial = AppSetting.builder()
                .settingKey("app.theme")
                .settingValue("dark")
                .description("Theme")
                .createdAt(originalTime)
                .updatedAt(originalTime)
                .build();
        repository.save(initial);

        LocalDateTime updatedTime = LocalDateTime.of(2026, 1, 2, 12, 0);
        AppSetting updated = AppSetting.builder()
                .settingKey("app.theme")
                .settingValue("light")
                .description("Updated theme")
                .createdAt(null)
                .updatedAt(updatedTime)
                .build();
        repository.save(updated);

        Optional<AppSetting> found = repository.findByKey("app.theme");
        assertThat(found).isPresent();
        assertThat(found.get().settingValue()).isEqualTo("light");
        assertThat(found.get().description()).isEqualTo("Updated theme");
        assertThat(found.get().createdAt()).isEqualTo(originalTime);
        assertThat(found.get().updatedAt()).isEqualTo(updatedTime);
    }

    @Test
    void findAll_returnsAllSortedByKey() {
        repository.save(AppSetting.of("z.key", "valueZ"));
        repository.save(AppSetting.of("a.key", "valueA"));
        repository.save(AppSetting.of("m.key", "valueM"));

        List<AppSetting> all = repository.findAll();
        assertThat(all).hasSize(3);
        assertThat(all).extracting(AppSetting::settingKey).containsExactly("a.key", "m.key", "z.key");
    }

    @Test
    void deleteByKey_removesSetting() {
        repository.save(AppSetting.of("temp.key", "123"));
        assertThat(repository.findByKey("temp.key")).isPresent();

        repository.deleteByKey("temp.key");
        assertThat(repository.findByKey("temp.key")).isEmpty();
    }

    @Test
    void existsByKey_returnsCorrectStatus() {
        repository.save(AppSetting.of("exist.key", "val"));

        assertThat(repository.existsByKey("exist.key")).isTrue();
        assertThat(repository.existsByKey("nonexistent")).isFalse();
        assertThat(repository.existsByKey(null)).isFalse();
        assertThat(repository.existsByKey("")).isFalse();
    }

    @Test
    void save_withInvalidSetting_throwsException() {
        assertThatThrownBy(() -> repository.save(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void save_withNullValue_storesNullSuccessfully() {
        AppSetting setting = AppSetting.builder()
                .settingKey("default_export_dir")
                .settingValue(null)
                .description("Unset dir")
                .build();
        repository.save(setting);

        Optional<AppSetting> found = repository.findByKey("default_export_dir");
        assertThat(found).isPresent();
        assertThat(found.get().settingValue()).isNull();
    }
}
