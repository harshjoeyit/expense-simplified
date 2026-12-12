package io.github.harshjoeyit.cli.command;

import io.github.harshjoeyit.cli.helper.OnboardingPromptHelper;
import io.github.harshjoeyit.service.InstrumentService;
import org.jline.terminal.Terminal;
import org.springframework.core.io.ResourceLoader;
import org.springframework.shell.command.annotation.Command;
import org.springframework.shell.standard.AbstractShellComponent;
import org.springframework.shell.style.TemplateExecutor;

import java.io.PrintWriter;

@Command(group = "Setup Commands")
public class SetupCommands extends AbstractShellComponent {

    private final OnboardingPromptHelper onboardingHelper;
    private final InstrumentService instrumentService;

    public SetupCommands(OnboardingPromptHelper onboardingHelper, InstrumentService instrumentService) {
        this.onboardingHelper = onboardingHelper;
        this.instrumentService = instrumentService;
    }

    @Command(
            command = "setup",
            description = "Run initial setup to add your bank accounts, cards, and friends"
    )
    public String runSetup() {
        if (onboardingHelper.isOnboarded()) {
            return "✓ Setup is already complete.\n"
                    + "Manage your setup anytime with: instrument-add, friend-add, rule-add, email-account-add";
        }

        Terminal terminal = safeGetTerminal();
        ResourceLoader resourceLoader = safeGetResourceLoader();
        TemplateExecutor templateExecutor = safeGetTemplateExecutor();

        printLine(terminal, "");
        printLine(terminal, "Welcome to expense-simplified! Let's get you set up in three quick steps.");
        printLine(terminal, "");
        printLine(terminal, "Step 1: Your Profile");
        if (!onboardingHelper.promptAndSaveUserProfile(terminal, resourceLoader, templateExecutor)) {
            return "⚠ Setup incomplete: your name is required to continue. Run 'setup'.";
        }

        printLine(terminal, "");
        printLine(terminal, "Step 2: Bank Accounts & Cards (Instruments)");
        printLine(terminal, "An instrument is a bank account or credit card whose statements you want to track.");

        boolean addMoreInstruments = true;
        while (addMoreInstruments) {
            onboardingHelper.promptAndAddInstrument(terminal, resourceLoader, templateExecutor);
            if (instrumentService.getAllInstruments().isEmpty()) {
                return "⚠ Setup incomplete: add at least one bank account or card to continue. Run 'setup' or 'instrument-add'.";
            }
            addMoreInstruments = onboardingHelper.promptYesNo(
                    "Add another bank account or card?", false, terminal, resourceLoader, templateExecutor);
        }

        printLine(terminal, "");
        printLine(terminal, "Step 3: Friends (Optional)");
        printLine(terminal, "Add friends if you split bills or shared expenses with anyone.");

        boolean addFriends = onboardingHelper.promptYesNo(
                "Do you split expenses with friends? Add a friend now?", false,
                terminal, resourceLoader, templateExecutor);
        while (addFriends) {
            onboardingHelper.promptAndAddFriend(terminal, resourceLoader, templateExecutor);
            addFriends = onboardingHelper.promptYesNo(
                    "Add another friend?", false, terminal, resourceLoader, templateExecutor);
        }

        onboardingHelper.markOnboarded();
        return """

                ✓ Setup complete!

                You are ready! Import your first statement with: import -f <file>

                💡 Tip: During 'review', press [r] on any transaction to save a rule for future imports.
                """;
    }

    private static void printLine(Terminal terminal, String text) {
        if (terminal != null) {
            PrintWriter writer = terminal.writer();
            writer.println(text);
            terminal.flush();
        }
    }

    private Terminal safeGetTerminal() {
        try {
            return getTerminal();
        } catch (Exception e) {
            return null;
        }
    }

    private ResourceLoader safeGetResourceLoader() {
        try {
            return getResourceLoader();
        } catch (Exception e) {
            return null;
        }
    }

    private TemplateExecutor safeGetTemplateExecutor() {
        try {
            return getTemplateExecutor();
        } catch (Exception e) {
            return null;
        }
    }
}
