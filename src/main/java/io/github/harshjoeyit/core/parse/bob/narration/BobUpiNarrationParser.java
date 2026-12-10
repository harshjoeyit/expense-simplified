package io.github.harshjoeyit.core.parse.bob.narration;

import io.github.harshjoeyit.core.parse.NarrationTooling;
import io.github.harshjoeyit.core.parse.exception.MalformedNarrationException;
import io.github.harshjoeyit.core.parse.model.NarrationParseResult;
import io.github.harshjoeyit.core.parse.model.NarrationType;
import io.github.harshjoeyit.core.parse.model.TxnMode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/**
 * Parses Bank of Baroda UPI narrations in the format:
 * {@code UPI/<12-digit-UTR>/<HH:mm:ss>/UPI/<upiId>/<optional-comment>}
 */
@Slf4j
@Component
public class BobUpiNarrationParser implements BobNarrationParser {

    private static final String UPI_PREFIX = "UPI/";
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final NarrationTooling narrationTooling;

    public BobUpiNarrationParser(NarrationTooling narrationTooling) {
        this.narrationTooling = narrationTooling;
    }

    @Override
    public boolean canParse(String narration) {
        return narration != null && narration.startsWith(UPI_PREFIX);
    }

    @Override
    public NarrationParseResult parse(String narration) throws MalformedNarrationException {
        if (!canParse(narration)) {
            throw new MalformedNarrationException("BoB UPI narration should start with 'UPI/'");
        }

        // Limit split to 6 parts so any remaining text (even containing '/') stays in the comment
        String[] parts = narration.split("/", 6);
        if (parts.length < 5) {
            throw new MalformedNarrationException("Incomplete BoB UPI narration: " + narration);
        }

        String rawRef = parts[1].trim();
        String utr = narrationTooling.extract12DigUpiUtr(rawRef);
        if (utr == null || !utr.equals(rawRef)) {
            throw new MalformedNarrationException("Missing or invalid UPI bank reference in: " + narration);
        }

        LocalTime txnTime;
        try {
            txnTime = LocalTime.parse(parts[2].trim(), TIME_FORMATTER);
        } catch (DateTimeParseException e) {
            throw new MalformedNarrationException("Invalid UPI transaction time in: " + narration);
        }

        if (!"UPI".equalsIgnoreCase(parts[3].trim())) {
            throw new MalformedNarrationException("Expected 'UPI' segment at position 4 in: " + narration);
        }

        String rawUpiSegment = parts[4].trim();
        String upiId = narrationTooling.extractPrefixUpiId(rawUpiSegment);
        // Require the entire segment to match so severely truncated IDs (e.g. @o, @) trigger fallback
        if (upiId == null || !upiId.equals(rawUpiSegment)) {
            throw new MalformedNarrationException("Missing or truncated UPI ID in: " + narration);
        }

        String userComment = (parts.length == 6 && !parts[5].isBlank()) ? parts[5].trim() : null;
        log.debug("Parsed BoB UPI narration: utr={}, time={}, upiId={}, comment={}", utr, txnTime, upiId, userComment);

        // BoB UPI narrations omit a separate payee name, so use upiId for both counterparty and counterpartyId
        return NarrationParseResult.builder()
                .narrationType(NarrationType.UPI)
                .txnMode(TxnMode.UPI)
                .counterparty(upiId)
                .counterpartyId(upiId)
                .bankReference(utr)
                .userComment(userComment)
                .transactionTime(txnTime)
                .build();
    }
}
