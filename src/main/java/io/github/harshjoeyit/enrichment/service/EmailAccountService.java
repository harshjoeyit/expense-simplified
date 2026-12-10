package io.github.harshjoeyit.enrichment.service;

import io.github.harshjoeyit.enrichment.client.ImapEmailReader;
import io.github.harshjoeyit.enrichment.model.ConnectionTestResult;
import io.github.harshjoeyit.enrichment.model.EmailAccount;
import io.github.harshjoeyit.enrichment.model.EmailAccountSaveResult;
import io.github.harshjoeyit.enrichment.repository.EmailAccountRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

@Slf4j
@Service
public class EmailAccountService {

    private static final Map<String, String> DOMAIN_HOST_MAP = Map.of(
            "gmail.com", "imap.gmail.com",
            "googlemail.com", "imap.gmail.com",
            "outlook.com", "outlook.office365.com",
            "hotmail.com", "outlook.office365.com",
            "live.com", "outlook.office365.com",
            "yahoo.com", "imap.mail.yahoo.com",
            "yahoo.co.in", "imap.mail.yahoo.com",
            "icloud.com", "imap.mail.me.com",
            "me.com", "imap.mail.me.com"
    );

    private final EmailAccountRepository emailAccountRepository;
    private final ImapEmailReader imapEmailReader;

    public EmailAccountService(
            EmailAccountRepository emailAccountRepository,
            ImapEmailReader imapEmailReader
    ) {
        this.emailAccountRepository = emailAccountRepository;
        this.imapEmailReader = imapEmailReader;
    }

    public List<EmailAccount> getAllAccounts() {
        return emailAccountRepository.findAll();
    }

    public Optional<EmailAccount> findByNameOrId(String identifier) {
        if (identifier == null || identifier.isBlank()) {
            return Optional.empty();
        }
        String trimmed = identifier.trim();
        Optional<EmailAccount> byName = emailAccountRepository.findByName(trimmed);
        if (byName.isPresent()) {
            return byName;
        }
        try {
            long id = Long.parseLong(trimmed);
            return emailAccountRepository.findById(id);
        } catch (NumberFormatException ignored) {
            return Optional.empty();
        }
    }

    public EmailAccountSaveResult addAccount(
            String name,
            String username,
            String password,
            String host,
            Integer port,
            Boolean ssl,
            List<String> platforms,
            Integer timeoutSeconds,
            List<String> folders,
            Boolean enabled
    ) {
        String cleanName = requireNonBlank(name, "Account name");
        String cleanUsername = validateEmail(username);
        String cleanPassword = requireNonBlank(password, "Password");
        String cleanHost = requireNonBlank(host, "IMAP host");

        if (emailAccountRepository.findByName(cleanName).isPresent()) {
            throw new IllegalArgumentException("Email account already exists: " + cleanName);
        }

        int finalPort = validatePort(port != null ? port : EmailAccount.DEFAULT_PORT);
        boolean finalSsl = ssl != null ? ssl : EmailAccount.DEFAULT_SSL;
        int finalTimeout = validateTimeout(timeoutSeconds != null ? timeoutSeconds : EmailAccount.DEFAULT_TIMEOUT_SECONDS);
        List<String> finalPlatforms = normalizePlatforms(platforms);
        List<String> finalFolders = (folders != null && !folders.isEmpty())
                ? validateAndNormalizeFolders(folders)
                : EmailAccount.DEFAULT_FOLDERS;
        boolean finalEnabled = enabled != null ? enabled : true;

        EmailAccount saved = emailAccountRepository.save(new EmailAccount(
                null, cleanName, cleanHost, finalPort, finalSsl,
                cleanUsername, cleanPassword, finalPlatforms, finalTimeout, finalFolders,
                finalEnabled, null, null
        ));
        log.info("Added email account [{}] ({})", saved.name(), saved.username());

        if (!saved.enabled()) {
            return new EmailAccountSaveResult(saved, true, null);
        }
        ConnectionTestResult test = testConnection(saved);
        return new EmailAccountSaveResult(saved, test.success(), test.errorMessage());
    }

    public EmailAccountSaveResult updateAccount(
            String identifier,
            String newName,
            String host,
            Integer port,
            Boolean ssl,
            String username,
            String password,
            List<String> platforms,
            Integer timeoutSeconds,
            List<String> folders,
            Boolean enabled
    ) {
        EmailAccount existing = findByNameOrId(identifier)
                .orElseThrow(() -> new IllegalArgumentException("Email account not found: " + identifier));

        String finalName = isNotBlank(newName) ? newName.trim() : existing.name();
        if (!finalName.equalsIgnoreCase(existing.name()) && emailAccountRepository.findByName(finalName).isPresent()) {
            throw new IllegalArgumentException("Email account already exists: " + finalName);
        }

        String finalHost = isNotBlank(host) ? host.trim() : existing.host();
        int finalPort = port != null ? validatePort(port) : existing.port();
        boolean finalSsl = ssl != null ? ssl : existing.ssl();
        String finalUsername = isNotBlank(username) ? validateEmail(username) : existing.username();
        String finalPassword = isNotBlank(password) ? password : existing.password();
        List<String> finalPlatforms = (platforms != null && !platforms.isEmpty())
                ? normalizePlatforms(platforms)
                : existing.platforms();
        int finalTimeout = timeoutSeconds != null ? validateTimeout(timeoutSeconds) : existing.timeoutSeconds();
        List<String> finalFolders = (folders != null && !folders.isEmpty())
                ? validateAndNormalizeFolders(folders)
                : existing.folders();
        boolean finalEnabled = enabled != null ? enabled : existing.enabled();

        EmailAccount updated = emailAccountRepository.update(new EmailAccount(
                existing.id(), finalName, finalHost, finalPort, finalSsl,
                finalUsername, finalPassword, finalPlatforms, finalTimeout, finalFolders,
                finalEnabled, existing.createdAt(), existing.updatedAt()
        ));
        log.info("Updated email account [{}] (id={})", updated.name(), updated.id());

        if (!updated.enabled()) {
            return new EmailAccountSaveResult(updated, true, null);
        }
        ConnectionTestResult test = testConnection(updated);
        return new EmailAccountSaveResult(updated, test.success(), test.errorMessage());
    }

    public EmailAccount deleteAccount(String identifier) {
        EmailAccount existing = findByNameOrId(identifier)
                .orElseThrow(() -> new IllegalArgumentException("Email account not found: " + identifier));
        emailAccountRepository.deleteById(existing.id());
        log.info("Deleted email account [{}] (id={})", existing.name(), existing.id());
        return existing;
    }

    public ConnectionTestResult testConnection(String identifier) {
        EmailAccount account = findByNameOrId(identifier)
                .orElseThrow(() -> new IllegalArgumentException("Email account not found: " + identifier));
        return testConnection(account);
    }

    public ConnectionTestResult testConnection(EmailAccount account) {
        if (!account.enabled()) {
            return new ConnectionTestResult(false, "Account is disabled");
        }
        try {
            imapEmailReader.testConnection(account);
            log.info("IMAP connection test succeeded for account [{}]", account.name());
            return new ConnectionTestResult(true, null);
        } catch (Exception e) {
            String msg = e.getMessage() != null && !e.getMessage().isBlank()
                    ? e.getMessage()
                    : e.getClass().getSimpleName();
            log.warn("IMAP connection test failed for account [{}]: {}", account.name(), msg);
            return new ConnectionTestResult(false, msg);
        }
    }

    public static String suggestHost(String email) {
        if (email == null || !email.contains("@")) {
            return null;
        }
        String domain = email.substring(email.indexOf('@') + 1).trim().toLowerCase(Locale.ROOT);
        return DOMAIN_HOST_MAP.get(domain);
    }

    private static List<String> normalizePlatforms(List<String> platforms) {
        if (platforms == null || platforms.isEmpty()) {
            return EmailAccount.DEFAULT_PLATFORMS;
        }
        List<String> normalized = platforms.stream()
                .filter(EmailAccountService::isNotBlank)
                .map(s -> s.trim().toUpperCase(Locale.ROOT))
                .distinct()
                .toList();
        return normalized.isEmpty() ? EmailAccount.DEFAULT_PLATFORMS : normalized;
    }

    private static List<String> validateAndNormalizeFolders(List<String> folders) {
        List<String> normalized = folders.stream()
                .filter(EmailAccountService::isNotBlank)
                .map(String::trim)
                .distinct()
                .toList();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("Folders must contain at least one valid folder name");
        }
        for (String folder : normalized) {
            if (folder.length() > 200 || folder.chars().anyMatch(Character::isISOControl)) {
                throw new IllegalArgumentException("Invalid IMAP folder name: " + folder);
            }
        }
        return normalized;
    }

    private static int validatePort(int port) {
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("Port must be between 1 and 65535, got: " + port);
        }
        return port;
    }

    private static int validateTimeout(int timeoutSeconds) {
        if (timeoutSeconds < 1 || timeoutSeconds > 300) {
            throw new IllegalArgumentException("Timeout must be between 1 and 300 seconds, got: " + timeoutSeconds);
        }
        return timeoutSeconds;
    }

    private static String validateEmail(String email) {
        String clean = requireNonBlank(email, "Email address");
        if (!clean.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
            throw new IllegalArgumentException("Invalid email address: " + clean);
        }
        return clean;
    }

    private static String requireNonBlank(String value, String fieldName) {
        if (!isNotBlank(value)) {
            throw new IllegalArgumentException(fieldName + " cannot be blank");
        }
        return value.trim();
    }

    private static boolean isNotBlank(String value) {
        return value != null && !value.trim().isEmpty();
    }
}
