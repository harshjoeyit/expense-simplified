package io.github.harshjoeyit.core.parse.bob.narration;

import io.github.harshjoeyit.core.parse.exception.MalformedNarrationException;
import io.github.harshjoeyit.core.parse.model.NarrationParseResult;
import io.github.harshjoeyit.core.parse.model.NarrationType;
import io.github.harshjoeyit.core.parse.model.TxnMode;
import org.springframework.stereotype.Component;

/**
 * Parses Bank of Baroda ACH narrations such as:
 * {@code ACHCR/ACMEINSURANCE/1234567890/999000111222}
 */
@Component
public class BobAchNarrationParser implements BobNarrationParser {

    @Override
    public boolean canParse(String narration) {
        return narration != null && (narration.startsWith("ACHCR/") || narration.startsWith("ACHDR/"));
    }

    @Override
    public NarrationParseResult parse(String narration) throws MalformedNarrationException {
        if (!canParse(narration)) {
            throw new MalformedNarrationException("BoB ACH narration should start with 'ACHCR/' or 'ACHDR/'");
        }

        String[] parts = narration.split("/");
        if (parts.length < 3 || parts[1].isBlank()) {
            throw new MalformedNarrationException("Malformed BoB ACH narration: " + narration);
        }

        String counterparty = parts[1].trim();
        String bankReference = parts.length >= 4 && !parts[3].isBlank()
                ? parts[3].trim()
                : (!parts[2].isBlank() ? parts[2].trim() : null);

        return NarrationParseResult.builder()
                .narrationType(NarrationType.TP)
                .txnMode(TxnMode.TP)
                .counterparty(counterparty)
                .bankReference(bankReference)
                .build();
    }
}
