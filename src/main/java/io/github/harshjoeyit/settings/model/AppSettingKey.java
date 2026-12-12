package io.github.harshjoeyit.settings.model;

import lombok.Getter;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

@Getter
public enum AppSettingKey {

    DEFAULT_EXPORT_DIR(
            "default_export_dir",
            "Default directory path for exported files",
            null,
            AppSettingKey::validateNonBlank
    ),
    DEFAULT_EXPORT_PROFILE(
            "default_export_profile",
            "Default export profile when --profile is omitted",
            "default",
            AppSettingKey::validateNonBlank
    ),
    CURRENCY_SYMBOL(
            "currency_symbol",
            "Currency symbol displayed in tables and prompts",
            "₹",
            AppSettingKey::validateNonBlank
    ),
    CURRENCY_CODE(
            "currency_code",
            "Standard 3-letter currency code (e.g. INR, USD, EUR)",
            "INR",
            AppSettingKey::validateCurrencyCode
    ),
    STATEMENTS_LIST_LIMIT(
            "statements_list_limit",
            "Default number of statements shown by statements command",
            "3",
            AppSettingKey::validatePositiveInteger
    ),
    ENRICHMENT_WAIT_TIMEOUT_SECONDS(
            "enrichment_wait_timeout_seconds",
            "Initial timeout in seconds to wait for email enrichment during review (5-300s)",
            "60",
            AppSettingKey::validateEnrichmentWaitTimeout
    ),
    ENRICHMENT_WAIT_EXTENSION_SECONDS(
            "enrichment_wait_extension_seconds",
            "Additional seconds to wait if email enrichment exceeds initial timeout (5-120s)",
            "30",
            AppSettingKey::validateEnrichmentWaitExtension
    ),
    EMAIL_ENRICHMENT_ENABLED(
            "email_enrichment_enabled",
            "Enable email receipt enrichment during import and review (true/false)",
            "true",
            AppSettingKey::validateBoolean
    ),
    ONBOARDING_COMPLETED(
            "onboarding_completed",
            "Whether initial user onboarding setup has been completed (true/false)",
            "false",
            AppSettingKey::validateBoolean
    ),
    USER_NAME(
            "user_name",
            "Your name as per bank records (used to personalize prompts and unlock PDFs)",
            null,
            AppSettingKey::validateUserName
    ),
    USER_DOB(
            "user_dob",
            "Your date of birth (DD-MM-YYYY, stored locally only to unlock bank PDFs)",
            null,
            AppSettingKey::validateDob
    );

    private final String key;
    private final String description;
    private final String defaultValue;
    private final Consumer<String> validator;

    AppSettingKey(String key, String description, String defaultValue, Consumer<String> validator) {
        this.key = key;
        this.description = description;
        this.defaultValue = defaultValue;
        this.validator = validator;
    }

    public void validate(String value) {
        if (validator != null) {
            validator.accept(value);
        }
    }

    public static Optional<AppSettingKey> fromKey(String keyStr) {
        if (keyStr == null || keyStr.isBlank()) {
            return Optional.empty();
        }
        String trimmed = keyStr.trim();
        for (AppSettingKey k : values()) {
            if (k.getKey().equalsIgnoreCase(trimmed)) {
                return Optional.of(k);
            }
        }
        return Optional.empty();
    }

    public static List<String> allKeys() {
        return Arrays.stream(values()).map(AppSettingKey::getKey).toList();
    }

    private static void validateNonBlank(String value) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException("Setting value must not be blank");
        }
    }

    private static void validateCurrencyCode(String value) {
        validateNonBlank(value);
        String trimmed = value.trim();
        if (!trimmed.matches("^[a-zA-Z]{3}$")) {
            throw new IllegalArgumentException("Currency code must be a 3-letter ISO code (e.g. INR, USD, EUR)");
        }
    }

    private static void validatePositiveInteger(String value) {
        validateNonBlank(value);
        try {
            int parsed = Integer.parseInt(value.trim());
            if (parsed <= 0) {
                throw new IllegalArgumentException("Value must be a positive integer greater than 0");
            }
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Value must be a valid integer, got: " + value);
        }
    }

    private static void validateEnrichmentWaitTimeout(String value) {
        validateIntegerRange(value, 5, 300, "enrichment_wait_timeout_seconds");
    }

    private static void validateEnrichmentWaitExtension(String value) {
        validateIntegerRange(value, 5, 120, "enrichment_wait_extension_seconds");
    }

    private static void validateIntegerRange(String value, int min, int max, String settingName) {
        validateNonBlank(value);
        try {
            int parsed = Integer.parseInt(value.trim());
            if (parsed < min || parsed > max) {
                throw new IllegalArgumentException(String.format(
                        "Setting '%s' must be between %d and %d seconds, got: %d",
                        settingName, min, max, parsed));
            }
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Value must be a valid integer, got: " + value);
        }
    }

    private static void validateBoolean(String value) {
        validateNonBlank(value);
        String trimmed = value.trim().toLowerCase();
        if (!"true".equals(trimmed) && !"false".equals(trimmed)) {
            throw new IllegalArgumentException("Value must be 'true' or 'false', got: " + value);
        }
    }

    public static void validateUserName(String value) {
        validateNonBlank(value);
        String trimmed = value.trim();
        String lettersOnly = trimmed.replaceAll("[^a-zA-Z]", "");
        if (lettersOnly.length() < 2 || !trimmed.matches("^[a-zA-Z][a-zA-Z .'-]*$")) {
            throw new IllegalArgumentException(
                    "Name must contain at least 2 letters and only letters, spaces, dots, hyphens, or apostrophes");
        }
    }

    public static LocalDate parseDob(String value) {
        validateNonBlank(value);
        String trimmed = value.trim();
        for (String pattern : List.of("dd-MM-uuuu", "uuuu-MM-dd", "dd/MM/uuuu")) {
            try {
                DateTimeFormatter fmt = DateTimeFormatter.ofPattern(pattern).withResolverStyle(ResolverStyle.STRICT);
                LocalDate parsed = LocalDate.parse(trimmed, fmt);
                if (parsed.isAfter(LocalDate.now())) {
                    throw new IllegalArgumentException("Date of birth cannot be in the future");
                }
                return parsed;
            } catch (DateTimeParseException ignored) {
            }
        }
        throw new IllegalArgumentException("Date of birth must be a valid date in DD-MM-YYYY format (for example: 15-08-1995)");
    }

    private static void validateDob(String value) {
        parseDob(value);
    }
}
