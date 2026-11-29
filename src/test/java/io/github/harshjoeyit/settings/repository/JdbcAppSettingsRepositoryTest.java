package io.github.harshjoeyit.settings.repository;

import io.github.harshjoeyit.settings.model.AppSetting;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.support.DependencyInjectionTestExecutionListener;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {
        "spring.shell.interactive.enabled=false",
        "spring.datasource.url=jdbc:sqlite:target/test-expense-simplified.db?journal_mode=WAL&foreign_keys=ON",
        "app.persistence=sqlite"
})
@TestExecutionListeners(listeners = {
        DependencyInjectionTestExecutionListener.class
})
class JdbcAppSettingsRepositoryTest {

    @Autowired
    private JdbcAppSettingsRepository repository;

    @Autowired
    private JdbcClient jdbcClient;

    @BeforeEach
    void setUp() {
        jdbcClient.sql("DELETE FROM app_settings").update();
    }

    @Test
    void saveAndFindByKey_storesAndRetrievesSetting() {
        AppSetting setting = AppSetting.of("export.default_profile", "notion", "Default export format");
        AppSetting saved = repository.save(setting);

        assertThat(saved.settingKey()).isEqualTo("export.default_profile");
        assertThat(saved.settingValue()).isEqualTo("notion");

        Optional<AppSetting> found = repository.findByKey("export.default_profile");
        assertThat(found).isPresent();
        assertThat(found.get().settingKey()).isEqualTo("export.default_profile");
        assertThat(found.get().settingValue()).isEqualTo("notion");
        assertThat(found.get().description()).isEqualTo("Default export format");
        assertThat(found.get().createdAt()).isNotNull();
        assertThat(found.get().updatedAt()).isNotNull();
    }

    @Test
    void save_withExistingKey_updatesValueAndPreservesCreatedAt() {
        LocalDateTime t1 = LocalDateTime.of(2026, 3, 1, 10, 0, 0);
        AppSetting initial = AppSetting.builder()
                .settingKey("export.format")
                .settingValue("csv")
                .description("Initial format")
                .createdAt(t1)
                .updatedAt(t1)
                .build();
        repository.save(initial);

        LocalDateTime t2 = LocalDateTime.of(2026, 3, 2, 11, 0, 0);
        AppSetting updated = AppSetting.builder()
                .settingKey("export.format")
                .settingValue("json")
                .description("Updated format")
                .createdAt(null)
                .updatedAt(t2)
                .build();
        repository.save(updated);

        Optional<AppSetting> found = repository.findByKey("export.format");
        assertThat(found).isPresent();
        assertThat(found.get().settingValue()).isEqualTo("json");
        assertThat(found.get().description()).isEqualTo("Updated format");
        assertThat(found.get().createdAt()).isEqualTo(t1);
        assertThat(found.get().updatedAt()).isEqualTo(t2);
    }

    @Test
    void findAll_returnsAllSortedByKey() {
        repository.save(AppSetting.of("c.key", "valC"));
        repository.save(AppSetting.of("a.key", "valA"));
        repository.save(AppSetting.of("b.key", "valB"));

        List<AppSetting> all = repository.findAll();
        assertThat(all).hasSize(3);
        assertThat(all).extracting(AppSetting::settingKey).containsExactly("a.key", "b.key", "c.key");
    }

    @Test
    void deleteByKey_removesSetting() {
        repository.save(AppSetting.of("del.key", "1"));
        assertThat(repository.findByKey("del.key")).isPresent();

        repository.deleteByKey("del.key");
        assertThat(repository.findByKey("del.key")).isEmpty();
    }

    @Test
    void existsByKey_checksExistence() {
        repository.save(AppSetting.of("present.key", "1"));

        assertThat(repository.existsByKey("present.key")).isTrue();
        assertThat(repository.existsByKey("missing.key")).isFalse();
    }

    @Test
    void save_withInvalidKey_throwsException() {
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
