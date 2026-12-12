package io.github.harshjoeyit.cli.helper;

import io.github.harshjoeyit.core.exception.DuplicateFriendException;
import io.github.harshjoeyit.core.exception.DuplicateInstrumentException;
import io.github.harshjoeyit.core.model.Instrument;
import io.github.harshjoeyit.core.model.StatementType;
import io.github.harshjoeyit.service.InstrumentService;
import io.github.harshjoeyit.settings.model.AppSettingKey;
import io.github.harshjoeyit.settings.service.SettingsService;
import io.github.harshjoeyit.split.model.Friend;
import io.github.harshjoeyit.split.service.FriendService;
import org.jline.terminal.Terminal;
import org.springframework.core.io.ResourceLoader;
import org.springframework.shell.component.support.SelectorItem;
import org.springframework.shell.style.TemplateExecutor;
import org.springframework.stereotype.Component;

import java.io.PrintWriter;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

@Component
public class OnboardingPromptHelper {

    private final InstrumentService instrumentService;
    private final FriendService friendService;
    private final SettingsService settingsService;
    private final TerminalPromptHelper promptHelper;

    public OnboardingPromptHelper(
            InstrumentService instrumentService,
            FriendService friendService,
            SettingsService settingsService,
            TerminalPromptHelper promptHelper
    ) {
        this.instrumentService = instrumentService;
        this.friendService = friendService;
        this.settingsService = settingsService;
        this.promptHelper = promptHelper;
    }

    public boolean isOnboarded() {
        boolean flagSet = settingsService.getSetting(AppSettingKey.ONBOARDING_COMPLETED)
                .map(Boolean::parseBoolean)
                .orElse(false);
        return flagSet || !instrumentService.getAllInstruments().isEmpty();
    }

    public void markOnboarded() {
        settingsService.setSetting(AppSettingKey.ONBOARDING_COMPLETED, "true");
    }

    public Optional<String> getUserFirstName() {
        return settingsService.getSetting(AppSettingKey.USER_NAME)
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(s -> s.split("\\s+")[0]);
    }

    public boolean promptYesNo(
            String title,
            boolean defaultYes,
            Terminal terminal,
            ResourceLoader resourceLoader,
            TemplateExecutor templateExecutor
    ) {
        List<SelectorItem<Boolean>> items = defaultYes
                ? List.of(SelectorItem.of("Yes", Boolean.TRUE), SelectorItem.of("No", Boolean.FALSE))
                : List.of(SelectorItem.of("No", Boolean.FALSE), SelectorItem.of("Yes", Boolean.TRUE));
        return promptHelper.promptSelectSingleItem(title, items, 2, terminal, resourceLoader, templateExecutor)
                .orElse(false);
    }

    public Optional<Instrument> promptAndAddInstrument(
            Terminal terminal,
            ResourceLoader resourceLoader,
            TemplateExecutor templateExecutor
    ) {
        String id = promptUniqueInstrumentId(terminal, resourceLoader, templateExecutor).orElse(null);
        if (id == null) {
            return Optional.empty();
        }

        List<SelectorItem<StatementType>> typeItems = Arrays.stream(StatementType.values())
                .map(type -> SelectorItem.of(type.getDisplayLabel(), type))
                .toList();
        StatementType type = promptHelper.promptSelectSingleItem(
                "Select statement type:", typeItems, typeItems.size(),
                terminal, resourceLoader, templateExecutor).orElse(null);
        if (type == null) {
            printMessage(terminal, "⚠ Statement type is required");
            return Optional.empty();
        }

        String description = promptHelper.promptString("Description:", null,
                terminal, resourceLoader, templateExecutor).orElse(null);
        if (isBlank(description)) {
            printMessage(terminal, "⚠ Description cannot be blank");
            return Optional.empty();
        }

        String lastFourDigits = promptValidLastFourDigits(terminal, resourceLoader, templateExecutor);

        try {
            Instrument saved = instrumentService.addInstrument(id, type, description, lastFourDigits);
            printMessage(terminal, String.format("✓ Instrument added: [%s] %s (%s)%s",
                    saved.id(), saved.description(), saved.statementType(),
                    saved.lastFourDigits() != null ? " - " + saved.lastFourDigits() : ""));
            return Optional.of(saved);
        } catch (IllegalArgumentException | DuplicateInstrumentException e) {
            printMessage(terminal, "⚠ " + e.getMessage());
            return Optional.empty();
        }
    }

    public boolean promptAndSaveUserProfile(
            Terminal terminal,
            ResourceLoader resourceLoader,
            TemplateExecutor templateExecutor
    ) {
        printMessage(terminal, "Why we ask: Your name personalizes the app and unlocks bank PDFs. All data stays local.");
        String validName = null;
        while (validName == null) {
            String entered = promptHelper.promptString(
                    "Full name (as printed on your bank statement, e.g. Arun Kumar Sharma):", null,
                    terminal, resourceLoader, templateExecutor).orElse(null);
            if (isBlank(entered)) {
                printMessage(terminal, "⚠ Name cannot be blank");
                return false;
            }
            try {
                AppSettingKey.USER_NAME.validate(entered);
                validName = entered.trim();
                String firstWordLetters = validName.split("\\s+")[0].replaceAll("[^a-zA-Z]", "");
                if (firstWordLetters.length() == 1) {
                    printMessage(terminal, "ℹ Note: PDF unlocking uses the first 4 letters of your name. Use your full name as printed on your bank statement if possible.");
                }
            } catch (IllegalArgumentException e) {
                printMessage(terminal, "⚠ " + e.getMessage());
            }
        }
        settingsService.setSetting(AppSettingKey.USER_NAME, validName);

        printMessage(terminal, "Why we ask: Date of birth is stored locally only to auto-unlock password-protected PDFs (press Enter to skip).");
        while (true) {
            String dobEntered = promptHelper.promptString(
                    "Date of birth (DD-MM-YYYY, optional):", null,
                    terminal, resourceLoader, templateExecutor).orElse(null);
            if (isBlank(dobEntered)) {
                break;
            }
            try {
                AppSettingKey.USER_DOB.validate(dobEntered);
                settingsService.setSetting(AppSettingKey.USER_DOB, dobEntered.trim());
                break;
            } catch (IllegalArgumentException e) {
                printMessage(terminal, "⚠ " + e.getMessage());
            }
        }
        return true;
    }

    private String promptValidLastFourDigits(
            Terminal terminal,
            ResourceLoader resourceLoader,
            TemplateExecutor templateExecutor
    ) {
        while (true) {
            String entered = promptHelper.promptString(
                    "Last 4 digits (optional, e.g. 1234 — helps identify your card/account and unlock some PDFs):",
                    null, terminal, resourceLoader, templateExecutor).orElse(null);
            if (isBlank(entered)) {
                return null;
            }
            try {
                return InstrumentService.validateLastFourDigits(entered);
            } catch (IllegalArgumentException e) {
                printMessage(terminal, "⚠ " + e.getMessage());
            }
        }
    }

    public Optional<String> promptUniqueInstrumentId(
            Terminal terminal,
            ResourceLoader resourceLoader,
            TemplateExecutor templateExecutor
    ) {
        while (true) {
            String id = promptHelper.promptString("Instrument ID (e.g. hdfc-salary-acc):", null,
                    terminal, resourceLoader, templateExecutor).orElse(null);
            if (isBlank(id)) {
                printMessage(terminal, "⚠ Instrument ID cannot be blank");
                return Optional.empty();
            }
            String trimmed = id.trim();
            if (instrumentService.findById(trimmed).isPresent()) {
                printMessage(terminal, String.format(
                        "⚠ Instrument already exists with ID: %s. Please enter a different ID.", trimmed));
                continue;
            }
            return Optional.of(trimmed);
        }
    }

    public Optional<String> promptSelectInstrument(
            String title,
            Terminal terminal,
            ResourceLoader resourceLoader,
            TemplateExecutor templateExecutor
    ) {
        List<Instrument> instruments = instrumentService.getAllInstruments();
        if (instruments.isEmpty()) {
            return Optional.empty();
        }
        List<SelectorItem<String>> items = instruments.stream()
                .map(inst -> SelectorItem.of(
                        String.format("%s (%s) - %s", inst.id(), inst.statementType(), inst.description()),
                        inst.id()))
                .toList();
        return promptHelper.promptSelectSingleItem(
                title, items, Math.min(items.size(), 10), terminal, resourceLoader, templateExecutor);
    }

    public Optional<Friend> promptAndAddFriend(
            Terminal terminal,
            ResourceLoader resourceLoader,
            TemplateExecutor templateExecutor
    ) {
        String name = promptHelper.promptString("Friend name:", null,
                terminal, resourceLoader, templateExecutor).orElse(null);
        if (isBlank(name)) {
            printMessage(terminal, "⚠ Friend name cannot be blank");
            return Optional.empty();
        }

        try {
            Friend saved = friendService.addFriend(name, null);
            printMessage(terminal, String.format("✓ Friend added: [%d] %s", saved.id(), saved.name()));
            return Optional.of(saved);
        } catch (IllegalArgumentException | DuplicateFriendException e) {
            printMessage(terminal, "⚠ " + e.getMessage());
            return Optional.empty();
        }
    }

    private static void printMessage(Terminal terminal, String message) {
        if (terminal != null) {
            PrintWriter writer = terminal.writer();
            writer.println(message);
            terminal.flush();
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
