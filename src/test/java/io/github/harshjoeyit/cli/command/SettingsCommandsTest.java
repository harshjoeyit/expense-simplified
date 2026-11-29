package io.github.harshjoeyit.cli.command;

import io.github.harshjoeyit.settings.model.AppSetting;
import io.github.harshjoeyit.settings.service.SettingsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SettingsCommandsTest {

    @Mock
    private SettingsService settingsService;

    private SettingsCommands settingsCommands;

    @BeforeEach
    void setUp() {
        settingsCommands = new SettingsCommands(settingsService);
    }

    @Test
    void listSettings_whenEmpty_returnsHelpMessage() {
        when(settingsService.getAllSettings()).thenReturn(List.of());

        String result = settingsCommands.listSettings();
        assertThat(result).contains("No settings found");
    }

    @Test
    void listSettings_withSettings_rendersTable() {
        when(settingsService.getAllSettings()).thenReturn(List.of(
                AppSetting.of("default_export_dir", "/Users/harshitgangwar/Documents/MyProjects/expense-simplified/export", "Default directory where CSV exports are saved"),
                AppSetting.of("currency_symbol", "₹", "Currency symbol used in displays and reports"),
                AppSetting.of("date_format", "yyyy-MM-dd", "Date format for displays and exports"),
                AppSetting.of("empty_setting", null, "Unset setting")
        ));

        String result = settingsCommands.listSettings();
        assertThat(result).contains("Key", "Value", "Description");
        assertThat(result).contains("default_export_dir");
        assertThat(result).contains("currency_symbol");
        assertThat(result).contains("₹");
        assertThat(result).contains("(not set)");
    }

    @Test
    void setSetting_withValidInput_setsAndReturnsSuccess() {
        doNothing().when(settingsService).setSetting("currency_code", "USD");

        String result = settingsCommands.setSetting("currency_code", "USD");
        assertThat(result).contains("✓ Setting 'currency_code' set to 'USD'");
        verify(settingsService).setSetting("currency_code", "USD");
    }

    @Test
    void setSetting_whenServiceThrowsException_returnsWarning() {
        doThrow(new IllegalArgumentException("Unknown setting: 'invalid_key'"))
                .when(settingsService).setSetting("invalid_key", "val");

        String result = settingsCommands.setSetting("invalid_key", "val");
        assertThat(result).contains("⚠ Unknown setting: 'invalid_key'");
    }

    @Test
    void getSetting_whenFound_returnsValue() {
        when(settingsService.getSetting("currency_code")).thenReturn(Optional.of("INR"));

        String result = settingsCommands.getSetting("currency_code");
        assertThat(result).isEqualTo("INR");
    }

    @Test
    void getSetting_whenNotFound_returnsWarning() {
        when(settingsService.getSetting("unknown_key")).thenReturn(Optional.empty());

        String result = settingsCommands.getSetting("unknown_key");
        assertThat(result).contains("⚠ Setting not found: unknown_key");
    }

    @Test
    void getSetting_withBlankKey_returnsWarning() {
        String result = settingsCommands.getSetting("   ");
        assertThat(result).contains("⚠ Setting key must not be blank");
        verifyNoInteractions(settingsService);
    }
}
