package io.github.harshjoeyit.settings.service;

import io.github.harshjoeyit.settings.model.AppSetting;
import io.github.harshjoeyit.settings.model.AppSettingKey;
import io.github.harshjoeyit.settings.repository.AppSettingsRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SettingsServiceTest {

    @Mock
    private AppSettingsRepository appSettingsRepository;

    private SettingsService settingsService;

    @BeforeEach
    void setUp() {
        settingsService = new SettingsService(appSettingsRepository);
    }

    @Test
    void getSetting_whenPresentInRepository_returnsPersistedValue() {
        AppSetting setting = AppSetting.of("currency_code", "USD", "Currency code");
        when(appSettingsRepository.findByKey("currency_code")).thenReturn(Optional.of(setting));

        Optional<String> val = settingsService.getSetting("currency_code");
        assertThat(val).isPresent().contains("USD");
    }

    @Test
    void getSetting_whenAbsentInRepository_returnsDefaultValueFromEnum() {
        when(appSettingsRepository.findByKey("currency_code")).thenReturn(Optional.empty());

        Optional<String> val = settingsService.getSetting("currency_code");
        assertThat(val).isPresent().contains("INR");
    }

    @Test
    void getSetting_whenKeyHasNoDefault_returnsEmpty() {
        when(appSettingsRepository.findByKey("default_export_dir")).thenReturn(Optional.empty());

        Optional<String> val = settingsService.getSetting("default_export_dir");
        assertThat(val).isEmpty();
    }

    @Test
    void getSetting_withNullOrBlankKey_returnsEmpty() {
        assertThat(settingsService.getSetting((String) null)).isEmpty();
        assertThat(settingsService.getSetting("   ")).isEmpty();
        verifyNoInteractions(appSettingsRepository);
    }

    @Test
    void setSetting_withKnownKey_validatesAndSavesWithAppDescription() {
        settingsService.setSetting("currency_code", "USD");

        ArgumentCaptor<AppSetting> captor = ArgumentCaptor.forClass(AppSetting.class);
        verify(appSettingsRepository).save(captor.capture());
        AppSetting saved = captor.getValue();
        assertThat(saved.settingKey()).isEqualTo("currency_code");
        assertThat(saved.settingValue()).isEqualTo("USD");
        assertThat(saved.description()).isEqualTo(AppSettingKey.CURRENCY_CODE.getDescription());
        assertThat(saved.createdAt()).isNotNull();
        assertThat(saved.updatedAt()).isNotNull();
    }

    @Test
    void setSetting_withInvalidValue_throwsValidationException() {
        assertThatThrownBy(() -> settingsService.setSetting("currency_code", "INVALID_123"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("3-letter ISO code");

        assertThatThrownBy(() -> settingsService.setSetting("statements_list_limit", "-1"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("positive integer greater than 0");

        verifyNoInteractions(appSettingsRepository);
    }

    @Test
    void setSetting_withUnknownKey_throwsException() {
        assertThatThrownBy(() -> settingsService.setSetting("unsupported_random_key", "val"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unknown setting");

        verifyNoInteractions(appSettingsRepository);
    }

    @Test
    void setSetting_withNullOrBlankKey_throwsException() {
        assertThatThrownBy(() -> settingsService.setSetting((String) null, "val"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Setting key must not be blank");
    }

    @Test
    void getAllSettings_whenRepositoryEmpty_returnsDefaultsFromEnum() {
        when(appSettingsRepository.findAll()).thenReturn(List.of());

        List<AppSetting> all = settingsService.getAllSettings();
        assertThat(all).hasSize(AppSettingKey.values().length);
        assertThat(all).anyMatch(s -> s.settingKey().equals("currency_symbol") && s.settingValue().equals("₹"));
        assertThat(all).anyMatch(s -> s.settingKey().equals("default_export_dir") && s.settingValue() == null);
    }

    @Test
    void getAllSettings_whenRepositoryHasEntries_returnsPersistedEntries() {
        AppSetting setting = AppSetting.of("currency_code", "EUR", "Currency");
        when(appSettingsRepository.findAll()).thenReturn(List.of(setting));

        List<AppSetting> all = settingsService.getAllSettings();
        assertThat(all).containsExactly(setting);
    }
}
