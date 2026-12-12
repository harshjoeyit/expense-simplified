package io.github.harshjoeyit.cli.helper;

import io.github.harshjoeyit.core.model.StatementType;
import io.github.harshjoeyit.core.repository.InMemoryInstrumentRepository;
import io.github.harshjoeyit.core.repository.InMemoryStatementRepository;
import io.github.harshjoeyit.service.InstrumentService;
import io.github.harshjoeyit.settings.model.AppSettingKey;
import io.github.harshjoeyit.settings.repository.InMemoryAppSettingsRepository;
import io.github.harshjoeyit.settings.service.SettingsService;
import io.github.harshjoeyit.split.repository.InMemoryFriendRepository;
import io.github.harshjoeyit.split.service.FriendService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;

import static org.assertj.core.api.Assertions.assertThat;

class StartupBannerRunnerTest {

    private SettingsService settingsService;
    private InstrumentService instrumentService;
    private ByteArrayOutputStream out;
    private StartupBannerRunner runner;

    @BeforeEach
    void setUp() {
        settingsService = new SettingsService(new InMemoryAppSettingsRepository());
        instrumentService = new InstrumentService(new InMemoryInstrumentRepository(), new InMemoryStatementRepository());
        FriendService friendService = new FriendService(new InMemoryFriendRepository());
        OnboardingPromptHelper onboardingHelper = new OnboardingPromptHelper(
                instrumentService, friendService, settingsService, new TerminalPromptHelper());
        out = new ByteArrayOutputStream();
        runner = new StartupBannerRunner(onboardingHelper, new PrintStream(out));
    }

    @Test
    void printBanner_whenNotOnboarded_showsWelcomeAndSetupHint() {
        runner.printBanner();

        assertThat(out.toString())
                .contains("expense-simplified")
                .contains("Run 'setup'");
    }

    @Test
    void printBanner_whenOnboardedFlagSet_omitsSetupHint() {
        settingsService.setSetting(AppSettingKey.ONBOARDING_COMPLETED, "true");
        settingsService.setSetting(AppSettingKey.USER_NAME, "Harshit Gangwar");

        runner.printBanner();

        assertThat(out.toString())
                .contains("expense-simplified")
                .contains("Welcome back, Harshit!")
                .contains("💡 Tip:")
                .doesNotContain("Run 'setup'");
    }

    @Test
    void printBanner_whenInstrumentExists_omitsSetupHint() {
        instrumentService.addInstrument("hdfc-acc", StatementType.HDFC_ACC, "HDFC", null);

        runner.printBanner();

        assertThat(out.toString())
                .contains("expense-simplified")
                .contains("💡 Tip:")
                .doesNotContain("Run 'setup'");
    }
}
