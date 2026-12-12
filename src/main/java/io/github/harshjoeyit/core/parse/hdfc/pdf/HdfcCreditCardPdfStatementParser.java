package io.github.harshjoeyit.core.parse.hdfc.pdf;

import io.github.harshjoeyit.core.model.NormalizedTransaction;
import io.github.harshjoeyit.core.model.TxnReviewStatus;
import io.github.harshjoeyit.core.parse.PdfParser;
import io.github.harshjoeyit.core.parse.exception.MalformedPdfException;
import io.github.harshjoeyit.core.parse.exception.PdfPasswordException;
import io.github.harshjoeyit.core.model.CounterpartyType;
import io.github.harshjoeyit.core.model.TxnDirection;
import io.github.harshjoeyit.core.model.TxnMode;
import io.github.harshjoeyit.core.model.TxnType;
import io.github.harshjoeyit.core.parse.util.ParseUtil;
import io.github.harshjoeyit.core.parse.util.PdfUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.File;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses HDFC Bank credit card PDF e-statements using X/Y coordinate spans so left-sidebar
 * promotional banners on Page 1 and non-transaction summary/GST tables are excluded.
 */
@Slf4j
@Service
public class HdfcCreditCardPdfStatementParser implements PdfParser {

    private static final DateTimeFormatter DATETIME_FORMATTER = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final Pattern DATE_TIME_PATTERN = Pattern.compile("^(\\d{2}/\\d{2}/\\d{4})\\|\\s*(\\d{2}:\\d{2})(?:\\s+(.*))?$");
    // Leading '+' marks credits; currency glyph may extract as ₹, C, Rs., or custom symbol before the amount
    private static final Pattern AMOUNT_PATTERN = Pattern.compile(
            "^(\\+\\s*)?(?:[^\\d\\s+-]+\\s*)*(\\d[\\d,]*\\.\\d{1,2})(?:\\s*(Cr|Dr))?$",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern EMI_PREFIX_PATTERN = Pattern.compile("^EMI\\s+");
    private static final Pattern PAGE_MARKER_PATTERN = Pattern.compile("^page\\s+\\d+\\s+of\\s+\\d+$", Pattern.CASE_INSENSITIVE);
    private static final Set<String> ELIGIBLE_CC_PAYMENT_DESCRIPTION = Set.of("CC PAYMENT", "CREDIT CARD PAYMENT");

    private static final List<String> TABLE_EXIT_PREFIXES = List.of(
            "eligible for",
            "transactions",
            "total amount",
            "convert to emi",
            "rewards program points summary",
            "important information",
            "useful links",
            "offers on your card"
    );

    @Override
    public List<NormalizedTransaction> parsePdf(File file, String password)
            throws PdfPasswordException, MalformedPdfException {
        List<PdfUtil.PdfLine> lines = PdfUtil.extractLines(file, password);
        return parseLines(lines, file.getName());
    }

    List<NormalizedTransaction> parseLines(List<PdfUtil.PdfLine> lines, String sourceName) {
        if (lines == null || lines.isEmpty()) {
            throw new MalformedPdfException("PDF contains no readable lines: " + sourceName);
        }

        TableColumns columns = null;
        boolean inTable = false;
        RowAccumulator currentRow = null;
        List<NormalizedTransaction> transactions = new ArrayList<>();

        for (PdfUtil.PdfLine line : lines) {
            if (line.spans().isEmpty()) {
                continue;
            }

            Optional<TableColumns> detectedColumns = detectTableHeader(line);
            if (detectedColumns.isPresent()) {
                if (currentRow != null) {
                    finalizeRow(currentRow, transactions);
                    currentRow = null;
                }
                columns = detectedColumns.get();
                inTable = true;
                continue;
            }

            if (!inTable || columns == null) {
                continue;
            }

            // Check page markers (e.g. "Page 1 of 3" at far left) before filtering out left-sidebar spans
            if (isPageMarker(line.spans()) || isSectionHeader(line.spans())) {
                if (currentRow != null) {
                    finalizeRow(currentRow, transactions);
                    currentRow = null;
                }
                inTable = false;
                continue;
            }

            // Drop Page 1 left-sidebar promotional banners that share Y coordinates with Domestic Transactions
            List<PdfUtil.PdfTextSpan> tableSpans = filterTableSpans(line.spans(), columns);
            if (tableSpans.isEmpty()) {
                continue;
            }

            if (isTableExitLine(tableSpans)) {
                if (currentRow != null) {
                    finalizeRow(currentRow, transactions);
                    currentRow = null;
                }
                inTable = false;
                continue;
            }

            if (isCardholderSubHeader(tableSpans)) {
                continue;
            }

            PdfUtil.PdfTextSpan firstSpan = tableSpans.get(0);
            Matcher dateTimeMatcher = firstSpan.startX() < columns.descriptionZoneStartX()
                    ? DATE_TIME_PATTERN.matcher(firstSpan.text().trim())
                    : null;

            if (dateTimeMatcher != null && dateTimeMatcher.matches()) {
                if (currentRow != null) {
                    finalizeRow(currentRow, transactions);
                }
                LocalDateTime dateTime = LocalDateTime.parse(
                        dateTimeMatcher.group(1) + " " + dateTimeMatcher.group(2),
                        DATETIME_FORMATTER
                );
                currentRow = new RowAccumulator(dateTime);

                String trailingDesc = dateTimeMatcher.group(3);
                if (trailingDesc != null && !trailingDesc.isBlank()) {
                    currentRow.descriptionParts.add(trailingDesc.trim());
                }
                appendSpansToRow(currentRow, tableSpans.subList(1, tableSpans.size()), columns);
            } else if (currentRow != null) {
                appendSpansToRow(currentRow, tableSpans, columns);
            }
        }

        if (currentRow != null) {
            finalizeRow(currentRow, transactions);
        }

        if (columns == null) {
            throw new MalformedPdfException("HDFC credit card transaction table header not found in PDF: " + sourceName);
        }

        log.info("Successfully parsed {} transactions from HDFC credit card PDF '{}'", transactions.size(), sourceName);
        return transactions;
    }

    private Optional<TableColumns> detectTableHeader(PdfUtil.PdfLine line) {
        PdfUtil.PdfTextSpan dateTimeSpan = null;
        PdfUtil.PdfTextSpan descriptionSpan = null;
        PdfUtil.PdfTextSpan amountSpan = null;
        PdfUtil.PdfTextSpan piSpan = null;

        for (PdfUtil.PdfTextSpan span : line.spans()) {
            String upper = span.text().trim().toUpperCase(Locale.ROOT);
            if (upper.startsWith("DATE & TIME") || upper.equals("DATE &TIME")) {
                dateTimeSpan = span;
            } else if (upper.equals("TRANSACTION DESCRIPTION")) {
                descriptionSpan = span;
            } else if (upper.equals("AMOUNT")) {
                amountSpan = span;
            } else if (upper.equals("PI")) {
                piSpan = span;
            }
        }

        if (dateTimeSpan != null && descriptionSpan != null && amountSpan != null) {
            return Optional.of(new TableColumns(dateTimeSpan, descriptionSpan, amountSpan, piSpan));
        }
        return Optional.empty();
    }

    private List<PdfUtil.PdfTextSpan> filterTableSpans(List<PdfUtil.PdfTextSpan> spans, TableColumns columns) {
        float minX = columns.dateTimeSpan.startX() - 15.0f;
        List<PdfUtil.PdfTextSpan> filtered = new ArrayList<>();
        for (PdfUtil.PdfTextSpan span : spans) {
            if (span.startX() >= minX) {
                filtered.add(span);
            }
        }
        return filtered;
    }

    private void appendSpansToRow(RowAccumulator row, List<PdfUtil.PdfTextSpan> spans, TableColumns columns) {
        float amountZoneStartX = columns.amountZoneStartX();
        float piZoneStartX = columns.piZoneStartX();

        for (PdfUtil.PdfTextSpan span : spans) {
            String text = span.text().trim();
            if (text.isEmpty()) {
                continue;
            }

            if (span.centerX() >= piZoneStartX) {
                // Ignore colored PI dot indicator at the far right
                continue;
            }
            if (span.centerX() >= amountZoneStartX) {
                row.amountParts.add(text);
            } else {
                // Strip standalone EMI pill span rendered between DATE & TIME and merchant description
                if (!"EMI".equals(text)) {
                    row.descriptionParts.add(text);
                }
            }
        }
    }

    private void finalizeRow(RowAccumulator row, List<NormalizedTransaction> out) {
        String amountText = String.join(" ", row.amountParts).trim();
        Matcher amountMatcher = AMOUNT_PATTERN.matcher(amountText);
        if (!amountMatcher.matches()) {
            log.warn("Skipping HDFC CC PDF row at {} with unrecognized amount '{}'. Description: {}",
                    row.dateTime, amountText, row.description());
            return;
        }

        boolean hasPlus = amountMatcher.group(1) != null;
        double amount = Math.abs(ParseUtil.parseAmount(amountMatcher.group(2)));
        String crDr = amountMatcher.group(3);
        TxnDirection direction = (hasPlus || "cr".equalsIgnoreCase(crDr))
                ? TxnDirection.CREDIT
                : TxnDirection.DEBIT;

        String description = cleanDescription(row.description());
        TxnType type = resolveTxnType(description, direction);
        CounterpartyType counterpartyType = type == TxnType.CREDIT_CARD_BILL_PAYMENT
                ? CounterpartyType.BANK
                : CounterpartyType.MERCHANT;
        LocalDateTime now = LocalDateTime.now();

        NormalizedTransaction txn = NormalizedTransaction.builder()
                .datetime(row.dateTime)
                .valueDatetime(row.dateTime)
                .amount(amount)
                .direction(direction)
                .type(type)
                .mode(TxnMode.CREDIT_CARD)
                .counterparty(description)
                .counterpartyType(counterpartyType)
                .userComment(null)
                .bankReference(null)
                .reviewStatus(TxnReviewStatus.PENDING)
                .rawTxn(row.toRawString(amountText))
                .createdAt(now)
                .updatedAt(now)
                .build();

        out.add(txn);
    }

    private String cleanDescription(String rawDescription) {
        String collapsed = rawDescription.trim().replaceAll("\\s+", " ");
        return EMI_PREFIX_PATTERN.matcher(collapsed).replaceFirst("").trim();
    }

    private TxnType resolveTxnType(String txnDescription, TxnDirection direction) {
        if (direction == TxnDirection.CREDIT && isCreditCardBillPayment(txnDescription)) {
            return TxnType.CREDIT_CARD_BILL_PAYMENT;
        }
        return direction == TxnDirection.CREDIT ? TxnType.REFUND : TxnType.PURCHASE;
    }

    private boolean isCreditCardBillPayment(String txnDescription) {
        String upper = txnDescription.toUpperCase(Locale.ROOT);
        for (String keyword : ELIGIBLE_CC_PAYMENT_DESCRIPTION) {
            if (upper.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    private boolean isPageMarker(List<PdfUtil.PdfTextSpan> spans) {
        return PAGE_MARKER_PATTERN.matcher(joinSpans(spans).toLowerCase(Locale.ROOT)).matches();
    }

    private boolean isSectionHeader(List<PdfUtil.PdfTextSpan> spans) {
        String lower = joinSpans(spans).toLowerCase(Locale.ROOT);
        return lower.equals("domestic transactions") || lower.equals("international transactions");
    }

    private boolean isTableExitLine(List<PdfUtil.PdfTextSpan> spans) {
        String joined = joinSpans(spans).toLowerCase(Locale.ROOT);
        if (PAGE_MARKER_PATTERN.matcher(joined).matches()) {
            return true;
        }
        for (String prefix : TABLE_EXIT_PREFIXES) {
            if (joined.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private boolean isCardholderSubHeader(List<PdfUtil.PdfTextSpan> spans) {
        String joined = joinSpans(spans).toLowerCase(Locale.ROOT);
        return joined.contains("[ckyc id");
    }

    private String joinSpans(List<PdfUtil.PdfTextSpan> spans) {
        StringBuilder sb = new StringBuilder();
        for (PdfUtil.PdfTextSpan span : spans) {
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(span.text().trim());
        }
        return sb.toString().trim();
    }

    private record TableColumns(
            PdfUtil.PdfTextSpan dateTimeSpan,
            PdfUtil.PdfTextSpan descriptionSpan,
            PdfUtil.PdfTextSpan amountSpan,
            PdfUtil.PdfTextSpan piSpan
    ) {
        float descriptionZoneStartX() {
            return (dateTimeSpan.endX() + descriptionSpan.startX()) / 2.0f;
        }

        float amountZoneStartX() {
            // Amount values (e.g. "+ ₹ 14,189.00") are right-aligned under AMOUNT and extend left of header startX
            return amountSpan.startX() - 45.0f;
        }

        float piZoneStartX() {
            return piSpan != null
                    ? (amountSpan.endX() + piSpan.startX()) / 2.0f
                    : amountSpan.endX() + 12.0f;
        }
    }

    private static final class RowAccumulator {
        private final LocalDateTime dateTime;
        private final List<String> descriptionParts = new ArrayList<>();
        private final List<String> amountParts = new ArrayList<>();

        private RowAccumulator(LocalDateTime dateTime) {
            this.dateTime = dateTime;
        }

        private String description() {
            return String.join(" ", descriptionParts).trim();
        }

        private String toRawString(String amountText) {
            return dateTime + " | " + description() + " | " + amountText;
        }
    }
}
