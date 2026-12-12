package io.github.harshjoeyit.cli.command;

import io.github.harshjoeyit.cli.helper.OnboardingPromptHelper;
import io.github.harshjoeyit.core.model.Instrument;
import io.github.harshjoeyit.core.model.StatementType;
import io.github.harshjoeyit.core.repository.InMemoryInstrumentRepository;
import io.github.harshjoeyit.core.repository.InMemoryStatementRepository;
import io.github.harshjoeyit.service.InstrumentService;
import io.github.harshjoeyit.settings.model.AppSettingKey;
import io.github.harshjoeyit.settings.repository.InMemoryAppSettingsRepository;
import io.github.harshjoeyit.settings.service.SettingsService;
import io.github.harshjoeyit.split.model.Friend;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SetupCommandsTest {

    private InstrumentService instrumentService;
    private SettingsService settingsService;
    private OnboardingPromptHelper onboardingHelper;
    private SetupCommands setupCommands;

    @BeforeEach
    void setUp() {
        instrumentService = new InstrumentService(new InMemoryInstrumentRepository(), new InMemoryStatementRepository());
        settingsService = new SettingsService(new InMemoryAppSettingsRepository());
        onboardingHelper = mock(OnboardingPromptHelper.class);
        setupCommands = new SetupCommands(onboardingHelper, instrumentService);
    }

    @Test
    void runSetup_whenAlreadyOnboarded_returnsInfoMessage() {
        when(onboardingHelper.isOnboarded()).thenReturn(true);

        String out = setupCommands.runSetup();

        assertThat(out)
                .contains("already complete")
                .contains("instrument-add")
                .contains("email-account-add");
    }

    @Test
    void runSetup_whenFirstInstrumentCancelled_doesNotMarkOnboarded() {
        when(onboardingHelper.isOnboarded()).thenReturn(false);
        when(onboardingHelper.promptAndSaveUserProfile(any(), any(), any())).thenReturn(true);
        when(onboardingHelper.promptAndAddInstrument(any(), any(), any())).thenReturn(Optional.empty());

        String out = setupCommands.runSetup();

        assertThat(out).contains("Setup incomplete");
        assertThat(settingsService.getSetting(AppSettingKey.ONBOARDING_COMPLETED)).contains("false");
    }

    @Test
    void runSetup_whenInstrumentAndFriendAdded_completesAndShowsReadyMessage() {
        when(onboardingHelper.isOnboarded()).thenReturn(false);
        when(onboardingHelper.promptAndSaveUserProfile(any(), any(), any())).thenReturn(true);
        when(onboardingHelper.promptAndAddInstrument(any(), any(), any())).thenAnswer(inv -> {
            Instrument saved = instrumentService.addInstrument("hdfc-acc", StatementType.HDFC_ACC, "HDFC", null);
            return Optional.of(saved);
        });
        when(onboardingHelper.promptYesNo(contains("another bank account"), anyBoolean(), any(), any(), any()))
                .thenReturn(false);
        when(onboardingHelper.promptYesNo(contains("split expenses"), anyBoolean(), any(), any(), any()))
                .thenReturn(true);
        when(onboardingHelper.promptAndAddFriend(any(), any(), any()))
                .thenReturn(Optional.of(new Friend(1, "Alice", null)));
        when(onboardingHelper.promptYesNo(contains("another friend"), anyBoolean(), any(), any(), any()))
                .thenReturn(false);

        String out = setupCommands.runSetup();

        assertThat(out)
                .contains("Setup complete")
                .contains("import -f <file>")
                .contains("[r]");
    }
}
