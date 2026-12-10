package io.github.harshjoeyit.cli.command;

import io.github.harshjoeyit.cli.helper.TerminalPromptHelper;
import io.github.harshjoeyit.enrichment.model.ConnectionTestResult;
import io.github.harshjoeyit.enrichment.model.EmailAccount;
import io.github.harshjoeyit.enrichment.model.EmailAccountSaveResult;
import io.github.harshjoeyit.enrichment.service.EmailAccountService;
import org.jline.terminal.Terminal;
import org.springframework.core.io.ResourceLoader;
import org.springframework.shell.command.annotation.Command;
import org.springframework.shell.command.annotation.Option;
import org.springframework.shell.component.support.SelectorItem;
import org.springframework.shell.standard.AbstractShellComponent;
import org.springframework.shell.style.TemplateExecutor;
import org.springframework.shell.table.ArrayTableModel;
import org.springframework.shell.table.BorderStyle;
import org.springframework.shell.table.CellMatchers;
import org.springframework.shell.table.SimpleHorizontalAligner;
import org.springframework.shell.table.TableBuilder;
import org.springframework.shell.table.TableModel;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

@Command(group = "Email Account Commands")
public class EmailAccountCommands extends AbstractShellComponent {

    private final EmailAccountService emailAccountService;
    private final TerminalPromptHelper promptHelper;

    public EmailAccountCommands(EmailAccountService emailAccountService, TerminalPromptHelper promptHelper) {
        this.emailAccountService = emailAccountService;
        this.promptHelper = promptHelper;
    }

    @Command(
            command = "email-accounts",
            alias = "email-account",
            description = "List all configured email accounts for receipt enrichment"
    )
    public String listEmailAccounts() {
        List<EmailAccount> accounts = emailAccountService.getAllAccounts();
        if (accounts.isEmpty()) {
            return "No email accounts found. Use 'email-account-add' to add one.";
        }
        return renderAccountsTable(accounts);
    }

    @Command(
            command = "email-account-add",
            description = "Add an email account for receipt enrichment"
    )
    public String addEmailAccount(
            @Option(longNames = "name", shortNames = 'n', description = "Account label (e.g. Personal Gmail)") String name,
            @Option(longNames = "username", shortNames = 'u', description = "Email address / IMAP username") String username,
            @Option(longNames = "password", shortNames = 'p', description = "App password") String password,
            @Option(longNames = "host", description = "IMAP server host (e.g. imap.gmail.com)") String host,
            @Option(longNames = "port", description = "IMAP port (default: 993)") Integer port,
            @Option(longNames = "ssl", description = "Use SSL/TLS (default: true)") String ssl,
            @Option(longNames = "platforms", description = "Comma-separated platforms (default: SWIGGY,AMAZON,FLIPKART)") String platforms,
            @Option(longNames = "timeout", description = "IMAP timeout in seconds (default: 15)") Integer timeout,
            @Option(longNames = "folders", description = "Comma-separated IMAP folders (default: [Gmail]/All Mail)") String folders,
            @Option(longNames = "enabled", description = "Enable account (default: true)") String enabled
    ) {
        try {
            String targetName = !isBlank(name)
                    ? name
                    : promptString("Account name (e.g. Personal Gmail):", null).orElse(null);
            if (isBlank(targetName)) {
                return "⚠ Account name cannot be blank";
            }

            String targetUsername = !isBlank(username)
                    ? username
                    : promptString("Email address:", null).orElse(null);
            if (isBlank(targetUsername)) {
                return "⚠ Email address cannot be blank";
            }

            String targetPassword = !isBlank(password)
                    ? password
                    : promptPassword("App Password:").orElse(null);
            if (isBlank(targetPassword)) {
                return "⚠ Password cannot be blank";
            }

            String suggestedHost = EmailAccountService.suggestHost(targetUsername);
            String targetHost = !isBlank(host)
                    ? host
                    : promptString("IMAP host:", suggestedHost).orElse(null);
            if (isBlank(targetHost)) {
                return "⚠ IMAP host cannot be blank";
            }

            List<String> targetPlatforms = !isBlank(platforms)
                    ? parseCsv(platforms)
                    : promptPlatforms(EmailAccount.DEFAULT_PLATFORMS);

            String defaultFoldersText = String.join(", ", EmailAccount.DEFAULT_FOLDERS);
            List<String> targetFolders = !isBlank(folders)
                    ? parseFoldersInput(folders)
                    : parseFoldersInput(promptString("IMAP folders (comma-separated):", defaultFoldersText).orElse(defaultFoldersText));

            EmailAccountSaveResult result = promptHelper.runWithSpinner(
                    "Connecting to " + targetHost.trim(),
                    () -> emailAccountService.addAccount(
                            targetName,
                            targetUsername,
                            targetPassword,
                            targetHost,
                            port,
                            parseOptionalBoolean(ssl, "ssl"),
                            targetPlatforms,
                            timeout,
                            targetFolders,
                            parseOptionalBoolean(enabled, "enabled")
                    ),
                    safeGetTerminal()
            );
            return formatSaveResult("Added", result);
        } catch (IllegalArgumentException e) {
            return "⚠ " + e.getMessage();
        }
    }

    @Command(
            command = "email-account-update",
            description = "Update an existing email account"
    )
    public String updateEmailAccount(
            @Option(longNames = "account", shortNames = 'a', description = "Account name or ID") String account,
            @Option(longNames = "name", shortNames = 'n', description = "New account label") String newName,
            @Option(longNames = "username", shortNames = 'u', description = "New email address / IMAP username") String username,
            @Option(longNames = "password", shortNames = 'p', description = "New app password") String password,
            @Option(longNames = "host", description = "New IMAP host") String host,
            @Option(longNames = "port", description = "New IMAP port") Integer port,
            @Option(longNames = "ssl", description = "Use SSL/TLS (true/false)") String ssl,
            @Option(longNames = "platforms", description = "Comma-separated platforms") String platforms,
            @Option(longNames = "timeout", description = "IMAP timeout in seconds") Integer timeout,
            @Option(longNames = "folders", description = "Comma-separated IMAP folders") String folders,
            @Option(longNames = "enabled", description = "Enable or disable account (true/false)") String enabled
    ) {
        try {
            String targetIdentifier = !isBlank(account)
                    ? account
                    : promptSelectAccount("Select email account to update:").orElse(null);
            if (isBlank(targetIdentifier)) {
                return "⚠ No email account selected";
            }

            EmailAccount existing = emailAccountService.findByNameOrId(targetIdentifier)
                    .orElseThrow(() -> new IllegalArgumentException("Email account not found: " + targetIdentifier));

            Boolean parsedSsl = parseOptionalBoolean(ssl, "ssl");
            Boolean parsedEnabled = parseOptionalBoolean(enabled, "enabled");

            boolean noUpdatesPassed = isBlank(newName) && isBlank(username) && isBlank(password)
                    && isBlank(host) && port == null && parsedSsl == null && isBlank(platforms)
                    && timeout == null && isBlank(folders) && parsedEnabled == null;

            String finalUsername = noUpdatesPassed
                    ? promptString("Email address:", existing.username()).orElse(existing.username())
                    : username;
            String finalPassword;
            if (noUpdatesPassed) {
                String enteredPassword = promptPassword("App Password (leave empty to keep current):").orElse(null);
                finalPassword = isBlank(enteredPassword) ? null : enteredPassword;
            } else {
                finalPassword = password;
            }
            String finalHost = noUpdatesPassed
                    ? promptString("IMAP host:", existing.host()).orElse(existing.host())
                    : host;
            List<String> finalPlatforms = noUpdatesPassed
                    ? promptPlatforms(existing.platforms())
                    : parseCsv(platforms);
            String existingFoldersText = existing.folders() != null && !existing.folders().isEmpty()
                    ? String.join(", ", existing.folders())
                    : String.join(", ", EmailAccount.DEFAULT_FOLDERS);
            List<String> finalFolders = noUpdatesPassed
                    ? parseFoldersInput(promptString("IMAP folders (comma-separated):", existingFoldersText).orElse(existingFoldersText))
                    : (!isBlank(folders) ? parseFoldersInput(folders) : null);
            Boolean finalEnabled = noUpdatesPassed
                    ? promptEnabled(existing.enabled()).orElse(existing.enabled())
                    : parsedEnabled;

            String spinnerHost = !isBlank(finalHost) ? finalHost.trim() : existing.host();
            EmailAccountSaveResult result = promptHelper.runWithSpinner(
                    "Connecting to " + spinnerHost,
                    () -> emailAccountService.updateAccount(
                            targetIdentifier,
                            newName,
                            finalHost,
                            port,
                            parsedSsl,
                            finalUsername,
                            finalPassword,
                            finalPlatforms,
                            timeout,
                            finalFolders,
                            finalEnabled
                    ),
                    safeGetTerminal()
            );
            return formatSaveResult("Updated", result);
        } catch (IllegalArgumentException e) {
            return "⚠ " + e.getMessage();
        }
    }

    @Command(
            command = "email-account-delete",
            description = "Delete an email account"
    )
    public String deleteEmailAccount(
            @Option(longNames = "account", shortNames = 'a', description = "Account name or ID") String account
    ) {
        try {
            String targetIdentifier = !isBlank(account)
                    ? account
                    : promptSelectAccount("Select email account to delete:").orElse(null);
            if (isBlank(targetIdentifier)) {
                return "⚠ No email account selected";
            }

            EmailAccount deleted = emailAccountService.deleteAccount(targetIdentifier);
            return String.format("✓ Deleted email account: %s", deleted.name());
        } catch (IllegalArgumentException e) {
            return "⚠ " + e.getMessage();
        }
    }

    @Command(
            command = "email-account-test",
            description = "Test IMAP login for an email account"
    )
    public String testEmailAccount(
            @Option(longNames = "account", shortNames = 'a', description = "Account name or ID") String account
    ) {
        try {
            String targetIdentifier = !isBlank(account)
                    ? account
                    : promptSelectAccount("Select email account to test:").orElse(null);
            if (isBlank(targetIdentifier)) {
                return "⚠ No email account selected";
            }

            EmailAccount target = emailAccountService.findByNameOrId(targetIdentifier)
                    .orElseThrow(() -> new IllegalArgumentException("Email account not found: " + targetIdentifier));

            if (!target.enabled()) {
                return String.format(
                        "⚠ Email account '%s' is disabled. Enable it with: email-account-update --account \"%s\" --enabled true",
                        target.name(), target.name());
            }

            ConnectionTestResult result = promptHelper.runWithSpinner(
                    "Connecting to " + target.host(),
                    () -> emailAccountService.testConnection(target),
                    safeGetTerminal()
            );
            if (result.success()) {
                return String.format("✓ Connection succeeded for '%s'", target.name());
            }
            return String.format("⚠ Connection failed for '%s': %s", target.name(), result.errorMessage());
        } catch (IllegalArgumentException e) {
            return "⚠ " + e.getMessage();
        }
    }

    private String formatSaveResult(String verb, EmailAccountSaveResult result) {
        EmailAccount acc = result.account();
        String base = String.format("✓ %s email account: %s (%s)", verb, acc.name(), acc.username());
        if (!acc.enabled()) {
            return base + String.format(
                    "\nAccount is disabled (connection test skipped). Enable it with: email-account-update --account \"%s\" --enabled true",
                    acc.name());
        }
        if (result.connectionOk()) {
            return base + "\n✓ Connection test succeeded";
        }
        return base + String.format("\n⚠ Connection test failed: %s\n  Use 'email-account-update' to fix and 'email-account-test' to retry.",
                result.connectionError());
    }

    private String renderAccountsTable(List<EmailAccount> accounts) {
        String[][] data = new String[accounts.size() + 1][6];
        data[0] = new String[]{"ID", "Name", "Email", "Host", "Platforms", "Enabled"};

        for (int i = 0; i < accounts.size(); i++) {
            EmailAccount acc = accounts.get(i);
            data[i + 1] = new String[]{
                    String.valueOf(acc.id()),
                    acc.name(),
                    acc.username(),
                    acc.host(),
                    acc.platforms() != null && !acc.platforms().isEmpty()
                            ? String.join(", ", acc.platforms())
                            : "-",
                    acc.enabled() ? "✅" : "❌"
            };
        }

        TableModel model = new ArrayTableModel(data);
        TableBuilder tableBuilder = new TableBuilder(model);
        tableBuilder.addFullBorder(BorderStyle.fancy_light);
        for (int row = 1; row <= accounts.size(); row++) {
            tableBuilder.on(CellMatchers.at(row, 5)).addAligner(SimpleHorizontalAligner.center);
        }
        return tableBuilder.build().render(120);
    }

    private Optional<String> promptString(String title, String defaultValue) {
        return promptHelper.promptString(
                title, defaultValue, safeGetTerminal(), safeGetResourceLoader(), safeGetTemplateExecutor()
        );
    }

    private Optional<String> promptPassword(String title) {
        return promptHelper.promptPassword(
                title, safeGetTerminal(), safeGetResourceLoader(), safeGetTemplateExecutor()
        );
    }

    private List<String> promptPlatforms(List<String> currentSelected) {
        List<SelectorItem<String>> items = EmailAccount.DEFAULT_PLATFORMS.stream()
                .map(platform -> SelectorItem.of(
                        platform,
                        platform,
                        true,
                        currentSelected != null && currentSelected.contains(platform)
                ))
                .toList();
        List<String> selected = promptHelper.promptSelectMultiItems(
                "Select platforms (Space to toggle, Enter to confirm):",
                items,
                safeGetTerminal(),
                safeGetResourceLoader(),
                safeGetTemplateExecutor()
        );
        return selected.isEmpty() ? null : selected;
    }

    private Optional<Boolean> promptEnabled(boolean current) {
        List<SelectorItem<Boolean>> items = current
                ? List.of(SelectorItem.of("✅ Enabled", Boolean.TRUE), SelectorItem.of("❌ Disabled", Boolean.FALSE))
                : List.of(SelectorItem.of("❌ Disabled", Boolean.FALSE), SelectorItem.of("✅ Enabled", Boolean.TRUE));
        return promptHelper.promptSelectSingleItem(
                "Account status:", items, 2, safeGetTerminal(), safeGetResourceLoader(), safeGetTemplateExecutor()
        );
    }

    private Optional<String> promptSelectAccount(String title) {
        List<EmailAccount> accounts = emailAccountService.getAllAccounts();
        if (accounts.isEmpty()) {
            return Optional.empty();
        }
        List<SelectorItem<String>> items = accounts.stream()
                .map(acc -> SelectorItem.of(
                        String.format("%s (%s) %s", acc.name(), acc.username(), acc.enabled() ? "✅" : "❌"),
                        acc.name()))
                .toList();
        return promptHelper.promptSelectSingleItem(
                title, items, Math.min(items.size(), 10), safeGetTerminal(), safeGetResourceLoader(), safeGetTemplateExecutor()
        );
    }

    private static Boolean parseOptionalBoolean(String raw, String fieldName) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim().toLowerCase();
        if ("true".equals(trimmed)) {
            return Boolean.TRUE;
        }
        if ("false".equals(trimmed)) {
            return Boolean.FALSE;
        }
        throw new IllegalArgumentException(fieldName + " must be 'true' or 'false', got: " + raw);
    }

    private static List<String> parseFoldersInput(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        List<String> parsed = parseCsv(raw);
        if (parsed == null || parsed.isEmpty()) {
            throw new IllegalArgumentException("Folders must contain at least one valid folder name");
        }
        return parsed;
    }

    private static List<String> parseCsv(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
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

    private Terminal safeGetTerminal() {
        try {
            return getTerminal();
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
