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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses standard ICICI Bank credit card monthly PDF statements
 * ({@code DD/MM/YYYY} single or dual date layout with {@code Cr}/{@code Dr} suffix).
 */
@Slf4j
@Service
public class IciciCreditCardMonthlyStatementParser implements PdfParser {

    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private static final Pattern DUAL_DATE_PATTERN = Pattern.compile(
            "(\\d{2}/\\d{2}/\\d{4})\\s+(\\d{2}/\\d{2}/\\d{4})\\s+(.+?)\\s+(\\d[\\d,]*\\.\\d{1,2})\\s*(Cr|Dr)?\\s*$",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern SINGLE_DATE_PATTERN = Pattern.compile(
            "(\\d{2}/\\d{2}/\\d{4})\\s+(.+?)\\s+(\\d[\\d,]*\\.\\d{1,2})\\s*(Cr|Dr)?\\s*$",
            Pattern.CASE_INSENSITIVE
    );

    // Optional leading serial/reference number in monthly "Spends Overview" rows
    private static final Pattern LEADING_SERNO_PATTERN = Pattern.compile("^(\\d{6,})\\s+(.+)$");

    private static final List<String> SUMMARY_KEYWORDS = List.of(
            "total amount due",
            "minimum amount due",
            "credit limit",
            "available credit",
            "statement period",
            "previous balance",
            "payment due date"
    );

    @Override
    public List<NormalizedTransaction> parsePdf(File file, String password)
            throws IOException, PdfPasswordException, MalformedPdfException {
        String text = PdfUtil.extractText(file, password);
        return parseText(text);
    }

    /**
     * Parses extracted PDF text for the ICICI monthly statement layout.
     */
    public List<NormalizedTransaction> parseText(String text) {
        if (text == null || text.isBlank()) {
            throw new MalformedPdfException("PDF text is empty.");
        }

        List<NormalizedTransaction> transactions = new ArrayList<>();
        for (String rawLine : text.split("\\R")) {
            String line = rawLine.trim();
            if (line.isEmpty()) {
                continue;
            }
            parseLine(line).ifPresent(transactions::add);
        }

        log.info("ICICI monthly PDF parser extracted {} transactions", transactions.size());
        return transactions;
    }

    private Optional<NormalizedTransaction> parseLine(String line) {
        Matcher dualMatcher = DUAL_DATE_PATTERN.matcher(line);
        if (dualMatcher.find()) {
            return buildMatchedTransaction(
                    dualMatcher.group(1),
                    dualMatcher.group(2),
                    dualMatcher.group(3),
                    dualMatcher.group(4),
                    dualMatcher.group(5),
                    line
            );
        }

        Matcher singleMatcher = SINGLE_DATE_PATTERN.matcher(line);
        if (singleMatcher.find()) {
            return buildMatchedTransaction(
                    singleMatcher.group(1),
                    null,
                    singleMatcher.group(2),
                    singleMatcher.group(3),
                    singleMatcher.group(4),
                    line
            );
        }

        return Optional.empty();
    }

    private Optional<NormalizedTransaction> buildMatchedTransaction(
            String txnDateStr,
            String valueDateStr,
            String rawDescription,
            String amountStr,
            String crDr,
            String rawLine
    ) {
        String description = rawDescription.trim();
        String refNumber = null;

        Matcher serNoMatcher = LEADING_SERNO_PATTERN.matcher(description);
        if (serNoMatcher.matches()) {
            refNumber = serNoMatcher.group(1);
            description = serNoMatcher.group(2).trim();
        }

        if (description.length() <= 2 || isSummaryLine(description)) {
            return Optional.empty();
        }

        try {
            LocalDate txnDate = LocalDate.parse(txnDateStr, DATE_FORMATTER);
            double amount = ParseUtil.parseAmount(amountStr);
            if (amount <= 0) {
                return Optional.empty();
            }

            TxnDirection direction = "cr".equalsIgnoreCase(crDr) ? TxnDirection.CREDIT : TxnDirection.DEBIT;
            NormalizedTransaction txn = IciciCreditCardParserSupport.buildTransaction(
                    txnDate,
                    amount,
                    direction,
                    description,
                    refNumber,
                    rawLine
            );

            if (valueDateStr != null) {
                txn.setValueDatetime(LocalDate.parse(valueDateStr, DATE_FORMATTER).atStartOfDay());
            }
            return Optional.of(txn);
        } catch (Exception e) {
            log.warn("Skipping malformed ICICI monthly PDF line '{}': {}", rawLine, e.getMessage());
            return Optional.empty();
        }
    }

    private boolean isSummaryLine(String description) {
        String lower = description.toLowerCase(Locale.ROOT);
        for (String keyword : SUMMARY_KEYWORDS) {
            if (lower.contains(keyword)) {
                return true;
            }
        }
        return false;
    }
}
