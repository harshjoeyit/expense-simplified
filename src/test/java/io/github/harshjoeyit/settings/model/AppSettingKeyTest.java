package io.github.harshjoeyit.settings.model;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AppSettingKeyTest {

    @Test
    void fromKey_findsKeyCaseInsensitive() {
        assertThat(AppSettingKey.fromKey("currency_code")).contains(AppSettingKey.CURRENCY_CODE);
        assertThat(AppSettingKey.fromKey("CURRENCY_CODE")).contains(AppSettingKey.CURRENCY_CODE);
        assertThat(AppSettingKey.fromKey("Currency_Code")).contains(AppSettingKey.CURRENCY_CODE);
        assertThat(AppSettingKey.fromKey("unknown_key")).isEmpty();
        assertThat(AppSettingKey.fromKey(null)).isEmpty();
        assertThat(AppSettingKey.fromKey("")).isEmpty();
    }

    @Test
    void validateCurrencyCode_validCodesPass() {
        AppSettingKey.CURRENCY_CODE.validate("INR");
        AppSettingKey.CURRENCY_CODE.validate("USD");
        AppSettingKey.CURRENCY_CODE.validate("eur");
    }

    @Test
    void validateCurrencyCode_invalidCodesThrowException() {
        assertThatThrownBy(() -> AppSettingKey.CURRENCY_CODE.validate("123"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("3-letter ISO code");

        assertThatThrownBy(() -> AppSettingKey.CURRENCY_CODE.validate("IN"))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> AppSettingKey.CURRENCY_CODE.validate("INRR"))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> AppSettingKey.CURRENCY_CODE.validate(""))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void validatePositiveInteger_validIntsPass() {
        AppSettingKey.STATEMENTS_LIST_LIMIT.validate("1");
        AppSettingKey.STATEMENTS_LIST_LIMIT.validate("10");
        AppSettingKey.STATEMENTS_LIST_LIMIT.validate("100");
    }

    @Test
    void validatePositiveInteger_invalidIntsThrowException() {
        assertThatThrownBy(() -> AppSettingKey.STATEMENTS_LIST_LIMIT.validate("0"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("positive integer greater than 0");

        assertThatThrownBy(() -> AppSettingKey.STATEMENTS_LIST_LIMIT.validate("-5"))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> AppSettingKey.STATEMENTS_LIST_LIMIT.validate("abc"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void validateNonBlank_validStringsPass() {
        AppSettingKey.CURRENCY_SYMBOL.validate("₹");
        AppSettingKey.CURRENCY_SYMBOL.validate("$");
    }

    @Test
    void validateNonBlank_blankStringsThrowException() {
        assertThatThrownBy(() -> AppSettingKey.CURRENCY_SYMBOL.validate(""))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> AppSettingKey.CURRENCY_SYMBOL.validate("   "))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> AppSettingKey.CURRENCY_SYMBOL.validate(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void validateEnrichmentWaitTimeout_validRangePasses() {
        AppSettingKey.ENRICHMENT_WAIT_TIMEOUT_SECONDS.validate("5");
        AppSettingKey.ENRICHMENT_WAIT_TIMEOUT_SECONDS.validate("60");
        AppSettingKey.ENRICHMENT_WAIT_TIMEOUT_SECONDS.validate("300");
    }

    @Test
    void validateEnrichmentWaitTimeout_outsideRangeThrowsException() {
        assertThatThrownBy(() -> AppSettingKey.ENRICHMENT_WAIT_TIMEOUT_SECONDS.validate("4"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must be between 5 and 300 seconds");

        assertThatThrownBy(() -> AppSettingKey.ENRICHMENT_WAIT_TIMEOUT_SECONDS.validate("301"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must be between 5 and 300 seconds");

        assertThatThrownBy(() -> AppSettingKey.ENRICHMENT_WAIT_TIMEOUT_SECONDS.validate("abc"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void validateEnrichmentWaitExtension_validRangePasses() {
        AppSettingKey.ENRICHMENT_WAIT_EXTENSION_SECONDS.validate("5");
        AppSettingKey.ENRICHMENT_WAIT_EXTENSION_SECONDS.validate("30");
        AppSettingKey.ENRICHMENT_WAIT_EXTENSION_SECONDS.validate("120");
    }

    @Test
    void validateEnrichmentWaitExtension_outsideRangeThrowsException() {
        assertThatThrownBy(() -> AppSettingKey.ENRICHMENT_WAIT_EXTENSION_SECONDS.validate("4"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must be between 5 and 120 seconds");

        assertThatThrownBy(() -> AppSettingKey.ENRICHMENT_WAIT_EXTENSION_SECONDS.validate("121"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must be between 5 and 120 seconds");

        assertThatThrownBy(() -> AppSettingKey.ENRICHMENT_WAIT_EXTENSION_SECONDS.validate("-10"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void validateEmailEnrichmentEnabled_validBooleansPass() {
        AppSettingKey.EMAIL_ENRICHMENT_ENABLED.validate("true");
        AppSettingKey.EMAIL_ENRICHMENT_ENABLED.validate("false");
        AppSettingKey.EMAIL_ENRICHMENT_ENABLED.validate("TRUE");
    }

    @Test
    void validateEmailEnrichmentEnabled_invalidValuesThrowException() {
        assertThatThrownBy(() -> AppSettingKey.EMAIL_ENRICHMENT_ENABLED.validate("yes"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("'true' or 'false'");
    }

    @Test
    void validateOnboardingCompleted_validBooleansPassAndInvalidThrow() {
        AppSettingKey.ONBOARDING_COMPLETED.validate("true");
        AppSettingKey.ONBOARDING_COMPLETED.validate("false");

        assertThatThrownBy(() -> AppSettingKey.ONBOARDING_COMPLETED.validate("invalid"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("'true' or 'false'");
    }

    @Test
    void validateUserName_validAndInvalidCases() {
        AppSettingKey.USER_NAME.validate("Harshit Gangwar");
        AppSettingKey.USER_NAME.validate("A. K. Sharma");

        assertThatThrownBy(() -> AppSettingKey.USER_NAME.validate("12345"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least 2 letters");

        assertThatThrownBy(() -> AppSettingKey.USER_NAME.validate("a"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least 2 letters");
    }

    @Test
    void validateUserDob_validAndInvalidCases() {
        AppSettingKey.USER_DOB.validate("15-08-1995");
        AppSettingKey.USER_DOB.validate("1995-08-15");

        assertThatThrownBy(() -> AppSettingKey.USER_DOB.validate("31-02-1995"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("DD-MM-YYYY");

        assertThatThrownBy(() -> AppSettingKey.USER_DOB.validate("01-01-2099"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("future");
    }
}
