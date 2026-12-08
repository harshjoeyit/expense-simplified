package io.github.harshjoeyit.core.parse.icici.pdf;

import io.github.harshjoeyit.core.model.NormalizedTransaction;
import io.github.harshjoeyit.core.parse.PdfParser;
import io.github.harshjoeyit.core.parse.exception.MalformedPdfException;
import io.github.harshjoeyit.core.parse.exception.PdfPasswordException;
import io.github.harshjoeyit.core.parse.model.TxnDirection;
import io.github.harshjoeyit.core.parse.util.ParseUtil;
import io.github.harshjoeyit.core.parse.util.PdfUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses ICICI Bank credit card annual PDF statements ({@code TRANSACTION DETAILS} layout
 * with {@code dd-MMM-yy} dates, {@code Ref. Number}, and negative amounts for credits).
 */
@Slf4j
@Service
public class IciciCreditCardAnnualStatementParser implements PdfParser {

    private static final DateTimeFormatter DATE_FORMATTER = new DateTimeFormatterBuilder()
            .parseCaseInsensitive()
            .appendPattern("dd-MMM-yy")
            .toFormatter(Locale.ENGLISH);

    private static final Pattern ROW_START_PATTERN = Pattern.compile(
            "^(\\d{2}-[A-Za-z]{3}-\\d{2})\\s+(.+)$"
    );

    // Ref. Number is optional and can be numeric (7433...) or alphanumeric (DP115080004412Yo6ByE)
    private static final Pattern LEADING_REF_PATTERN = Pattern.compile(
            "^((?=\\S*\\d)[A-Za-z0-9]{10,})\\s+(.+)$"
    );

    // Trailing columns: optional currency code, international amount, and INR amount
    private static final Pattern TRAILING_AMOUNTS_PATTERN = Pattern.compile(
            "^(.+?)\\s+(?:([A-Z]{3})\\s+)?(-?\\d[\\d,]*\\.\\d{1,2})\\s+(-?\\d[\\d,]*\\.\\d{1,2})$"
    );

    private static final List<String> NOISE_PREFIXES = List.of(
            "the category of service:",
            "registrationno.",
            "registered office is icici",
            "this is an authenticated",
            "sincerely,",
            "team icici",
            "important messages",
            "safe banking tips",
            "icici bank credit cards",
            "hsn code",
            "our registered office",
            "making only minimum payment",
            "please pay your credit card",
            "for payments made through",
            "for any clarification",
            "* mark-up fee",
            "customer name",
            "card account no",
            "statement period",
            "transaction details",
            "card number",
            "date ref. number",
            "amount amount(in",
            "credit card e-statement"
    );

    @Override
    public List<NormalizedTransaction> parsePdf(File file, String password)
            throws PdfPasswordException, MalformedPdfException {
        String text = PdfUtil.extractText(file, password);
        return parseText(text);
    }

    /**
     * Parses extracted PDF text for the ICICI annual statement layout.
     */
    public List<NormalizedTransaction> parseText(String text) {
        if (text == null || text.isBlank()) {
            throw new MalformedPdfException("PDF text is empty.");
        }

        List<String> transactionBlocks = groupTransactionBlocks(text);
        List<NormalizedTransaction> transactions = new ArrayList<>();

        for (String block : transactionBlocks) {
            parseBlock(block).ifPresent(transactions::add);
        }

        log.info("ICICI annual PDF parser extracted {} transactions", transactions.size());
        return transactions;
    }

    private List<String> groupTransactionBlocks(String text) {
        // break at /r, /r/n, /n, or old unicode line breaks
        String[] rawLines = text.split("\\R");
        List<String> blocks = new ArrayList<>();
        StringBuilder current = null;

        for (String rawLine : rawLines) {
            String line = rawLine.trim();
            if (line.isEmpty()) {
                continue;
            }

            // Assumes Date, Ref. Number, and the start of Transaction Details fit on the first line;
            // only description/amounts wrap
            if (ROW_START_PATTERN.matcher(line).matches()) {
                if (current != null) {
                    blocks.add(current.toString());
                }
                current = new StringBuilder(line);
                continue;
            }

            if (isNoiseLine(line)) {
                if (current != null) {
                    blocks.add(current.toString());
                    current = null;
                }
                continue;
            }

            // Continuation of a wrapped description or trailing amounts on the next line
            if (current != null) {
                current = appendContinuation(current, line);
            }
        }

        if (current != null) {
            blocks.add(current.toString());
        }
        return blocks;
    }

    /**
     * Handles both wrap orders produced by PDFBox: amounts on a subsequent line,
     * or wrapped description text (transaction details) appearing after the amounts line.
     */
    private StringBuilder appendContinuation(StringBuilder current, String continuation) {
        String existing = current.toString();
        Matcher existingAmounts = TRAILING_AMOUNTS_PATTERN.matcher(existing);

        if (existingAmounts.matches() && !TRAILING_AMOUNTS_PATTERN.matcher(continuation).matches()) {
            // Keep trailing international + INR amounts at the end so the wrapped fragment joins the description
            String head = existingAmounts.group(1);
            String currency = existingAmounts.group(2);
            String intlAmt = existingAmounts.group(3);
            String inrAmt = existingAmounts.group(4);

            StringBuilder rebuilt = new StringBuilder(head)
                    .append(' ')
                    .append(continuation)
                    .append(' ');
            if (currency != null) {
                rebuilt.append(currency).append(' ');
            }
            rebuilt.append(intlAmt).append(' ').append(inrAmt);
            return rebuilt;
        }

        return current.append(' ').append(continuation);
    }

    private java.util.Optional<NormalizedTransaction> parseBlock(String block) {
        Matcher rowMatcher = ROW_START_PATTERN.matcher(block);
        if (!rowMatcher.matches()) {
            return java.util.Optional.empty();
        }

        String dateStr = rowMatcher.group(1);
        String rest = rowMatcher.group(2).trim();

        Matcher amountMatcher = TRAILING_AMOUNTS_PATTERN.matcher(rest);
        if (!amountMatcher.matches()) {
            log.warn("Skipping ICICI annual PDF row with unrecognized amount format: {}", block);
            return java.util.Optional.empty();
        }

        String detailsWithOptionalRef = amountMatcher.group(1).trim();
        String refNumber = null;
        String description = detailsWithOptionalRef;

        Matcher refMatcher = LEADING_REF_PATTERN.matcher(detailsWithOptionalRef);
        if (refMatcher.matches()) {
            refNumber = refMatcher.group(1);
            description = refMatcher.group(2).trim();
        }

        String inrAmountStr = amountMatcher.group(4);

        try {
            LocalDate date = LocalDate.parse(dateStr, DATE_FORMATTER);
            double rawAmount = ParseUtil.parseAmount(inrAmountStr);
            TxnDirection direction = rawAmount < 0 ? TxnDirection.CREDIT : TxnDirection.DEBIT;

            return java.util.Optional.of(
                    IciciCreditCardParserSupport.buildTransaction(
                            date,
                            rawAmount,
                            direction,
                            description,
                            refNumber,
                            block
                    )
            );
        } catch (Exception e) {
            log.warn("Skipping malformed ICICI annual PDF row '{}': {}", block, e.getMessage());
            return java.util.Optional.empty();
        }
    }

    private boolean isNoiseLine(String line) {
        String lower = line.toLowerCase(Locale.ROOT);
        for (String prefix : NOISE_PREFIXES) {
            if (lower.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }
}
