package io.github.harshjoeyit.core.parse.bob.pdf;

import io.github.harshjoeyit.core.model.NormalizedTransaction;
import io.github.harshjoeyit.core.model.TxnReviewStatus;
import io.github.harshjoeyit.core.parse.PdfParser;
import io.github.harshjoeyit.core.parse.bob.narration.BobNarrationParser;
import io.github.harshjoeyit.core.parse.exception.MalformedPdfException;
import io.github.harshjoeyit.core.parse.exception.PdfPasswordException;
import io.github.harshjoeyit.core.parse.model.NarrationParseResult;
import io.github.harshjoeyit.core.parse.model.TxnDirection;
import io.github.harshjoeyit.core.parse.model.TxnMode;
import io.github.harshjoeyit.core.parse.util.ParseUtil;
import io.github.harshjoeyit.core.parse.util.PdfUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.File;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses Bank of Baroda (BoB) account PDF statements using X/Y column coordinates
 * and running-balance validation to distinguish {@code WITHDRAWAL (DR)} from {@code DEPOSIT (CR)}.
 */
@Slf4j
@Service
public class BobAccountStatementParser implements PdfParser {

    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    private static final Pattern DATE_PATTERN = Pattern.compile("^\\d{2}-\\d{2}-\\d{4}$");
    private static final Pattern AMOUNT_PATTERN = Pattern.compile("^\\d[\\d,]*\\.\\d{1,2}$");
    private static final Pattern BALANCE_PATTERN = Pattern.compile("^(-?\\d[\\d,]*\\.\\d{1,2})(?:\\s*(Cr|Dr))?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern PAGE_MARKER_PATTERN = Pattern.compile("^Page\\s+\\d+\\s*\\|\\s*\\d+$", Pattern.CASE_INSENSITIVE);
    private static final double BALANCE_TOLERANCE = 0.02;

    private static final List<String> END_OF_TABLE_PREFIXES = List.of(
            "abbreviations",
            "account related other information",
            "nominee details",
            "important messages",
            "https://www.bankofbaroda.in",
            "customer care"
    );

    private final Set<BobNarrationParser> narrationParsers;

    public BobAccountStatementParser(Set<BobNarrationParser> narrationParsers) {
        this.narrationParsers = narrationParsers != null ? narrationParsers : Collections.emptySet();
    }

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
        List<TableEntry> tableEntries = new ArrayList<>();

        for (PdfUtil.PdfLine line : lines) {
            if (line.spans().isEmpty()) {
                continue;
            }

            Optional<TableColumns> detectedColumns = detectTableHeader(line);
            if (detectedColumns.isPresent()) {
                columns = detectedColumns.get();
                inTable = true;
                continue;
            }

            if (!inTable) {
                continue;
            }

            if (isTableExitLine(line)) {
                inTable = false;
                continue;
            }

            PdfUtil.PdfTextSpan firstSpan = line.spans().get(0);
            // Only treat dd-MM-yyyy as a row date when it sits in the DATE column (not wrapped narration text
            // like "Int.Pd:01-08-2026 to\n31-10-2026" where "31-10-2026" is left-aligned inside NARRATION)
            boolean inDateColumn = columns != null && firstSpan.startX() <= columns.dateZoneEndX();
            boolean hasDate = inDateColumn && DATE_PATTERN.matcher(firstSpan.text().trim()).matches();
            boolean opening = hasDate && isOpeningBalanceRow(line);
            boolean closing = hasDate && isClosingBalanceRow(line);
            tableEntries.add(new TableEntry(line, columns, hasDate, opening, closing));

            if (closing) {
                inTable = false;
            }
        }

        if (columns == null) {
            throw new MalformedPdfException("Bank of Baroda transaction table header not found in PDF: " + sourceName);
        }

        List<RowAccumulator> rows = assembleTransactionRows(tableEntries);
        Double previousBalance = null;
        List<NormalizedTransaction> transactions = new ArrayList<>();

        for (RowAccumulator row : rows) {
            if (row.openingBalance != null) {
                previousBalance = row.openingBalance;
                continue;
            }
            previousBalance = finalizeRow(row, row.columns, previousBalance, transactions);
        }

        log.info("Successfully parsed {} transactions from Bank of Baroda statement '{}'", transactions.size(), sourceName);
        return transactions;
    }

    /**
     * Groups table lines into transactions by assigning each dateless line to its nearest same-page
     * DATE anchor, supporting vertically-centered, bottom-aligned, and top-aligned DATE rows.
     */
    private List<RowAccumulator> assembleTransactionRows(List<TableEntry> entries) {
        int[] prevAnchorIndexForEntry = new int[entries.size()];
        int[] nextAnchorIndexForEntry = new int[entries.size()];
        List<TableEntry> anchorEntries = new ArrayList<>();
        List<RowAccumulator> anchors = new ArrayList<>();

        int lastAnchor = -1;
        for (int i = 0; i < entries.size(); i++) {
            TableEntry entry = entries.get(i);
            if (entry.hasDate) {
                lastAnchor = anchors.size();
                anchorEntries.add(entry);
                if (entry.opening) {
                    Double openBal = extractBalanceFromSummaryRow(entry.line, entry.columns).orElse(null);
                    anchors.add(RowAccumulator.openingBalance(openBal));
                } else if (entry.closing) {
                    anchors.add(RowAccumulator.closingBalance());
                } else {
                    LocalDate date = LocalDate.parse(entry.line.spans().get(0).text().trim(), DATE_FORMATTER);
                    anchors.add(new RowAccumulator(date, entry.columns));
                }
            }
            prevAnchorIndexForEntry[i] = lastAnchor;
        }

        if (anchors.isEmpty()) {
            return List.of();
        }

        int nextAnchor = -1;
        for (int i = entries.size() - 1; i >= 0; i--) {
            if (entries.get(i).hasDate) {
                // Find the anchor index corresponding to this entry
                nextAnchor = prevAnchorIndexForEntry[i];
            }
            nextAnchorIndexForEntry[i] = nextAnchor;
        }

        // Iterating top-to-bottom preserves exact visual order: above-anchor lines, anchor line, below-anchor lines
        for (int i = 0; i < entries.size(); i++) {
            TableEntry entry = entries.get(i);
            if (entry.hasDate) {
                int anchorIdx = prevAnchorIndexForEntry[i];
                RowAccumulator anchorRow = anchors.get(anchorIdx);
                if (!anchorRow.isSummary()) {
                    List<PdfUtil.PdfTextSpan> spans = entry.line.spans();
                    appendSpansToRow(anchorRow, spans.subList(1, spans.size()), entry.columns);
                }
                continue;
            }

            int prevIdx = prevAnchorIndexForEntry[i];
            int nextIdx = nextAnchorIndexForEntry[i];
            int targetIdx = chooseAnchorForLine(entry, prevIdx, nextIdx, anchorEntries, anchors);
            if (targetIdx >= 0 && !anchors.get(targetIdx).isSummary()) {
                appendSpansToRow(anchors.get(targetIdx), entry.line.spans(), entry.columns);
            }
        }

        List<RowAccumulator> result = new ArrayList<>();
        for (RowAccumulator row : anchors) {
            if (!row.closing) {
                result.add(row);
            }
        }
        return result;
    }

    private int chooseAnchorForLine(
            TableEntry entry,
            int prevIdx,
            int nextIdx,
            List<TableEntry> anchorEntries,
            List<RowAccumulator> anchors
    ) {
        boolean prevValid = prevIdx >= 0 && !anchors.get(prevIdx).isSummary()
                && entry.line.pageNumber() == anchorEntries.get(prevIdx).line.pageNumber();
        boolean nextValid = nextIdx >= 0 && !anchors.get(nextIdx).isSummary()
                && entry.line.pageNumber() == anchorEntries.get(nextIdx).line.pageNumber();

        if (!prevValid && nextValid) {
            return nextIdx;
        }
        if (prevValid && !nextValid) {
            return prevIdx;
        }
        if (!prevValid) {
            return -1;
        }

        float distPrev = Math.abs(entry.line.y() - anchorEntries.get(prevIdx).line.y());
        float distNext = Math.abs(anchorEntries.get(nextIdx).line.y() - entry.line.y());
        if (Math.abs(distNext - distPrev) > 1.0f) {
            return distNext < distPrev ? nextIdx : prevIdx;
        }

        String textUpper = joinLineSpans(entry.line).toUpperCase(Locale.ROOT);
        boolean startsNewNarration = textUpper.startsWith("UPI/") || textUpper.startsWith("ACH");
        return startsNewNarration ? nextIdx : prevIdx;
    }

    private Optional<TableColumns> detectTableHeader(PdfUtil.PdfLine line) {
        PdfUtil.PdfTextSpan dateSpan = null;
        PdfUtil.PdfTextSpan narrationSpan = null;
        PdfUtil.PdfTextSpan chqSpan = null;
        PdfUtil.PdfTextSpan withdrawalSpan = null;
        PdfUtil.PdfTextSpan depositSpan = null;
        PdfUtil.PdfTextSpan balanceSpan = null;

        for (PdfUtil.PdfTextSpan span : line.spans()) {
            String upper = span.text().trim().toUpperCase(Locale.ROOT);
            if (upper.equals("DATE")) {
                dateSpan = span;
            } else if (upper.equals("NARRATION")) {
                narrationSpan = span;
            } else if (upper.startsWith("CHQ")) {
                chqSpan = span;
            } else if (upper.startsWith("WITHDRAWAL")) {
                withdrawalSpan = span;
            } else if (upper.startsWith("DEPOSIT")) {
                depositSpan = span;
            } else if (upper.equals("BALANCE")) {
                balanceSpan = span;
            }
        }

        if (dateSpan != null && narrationSpan != null && withdrawalSpan != null && depositSpan != null && balanceSpan != null) {
            return Optional.of(new TableColumns(dateSpan, narrationSpan, chqSpan, withdrawalSpan, depositSpan, balanceSpan));
        }
        return Optional.empty();
    }

    private void appendSpansToRow(RowAccumulator row, List<PdfUtil.PdfTextSpan> spans, TableColumns columns) {
        float amountZoneStartX = columns.amountZoneStartX();
        float balanceZoneStartX = columns.balanceZoneStartX();

        for (PdfUtil.PdfTextSpan span : spans) {
            String text = span.text().trim();
            if (text.isEmpty()) {
                continue;
            }

            if (span.centerX() >= balanceZoneStartX) {
                parseBalanceText(text).ifPresent(bal -> row.balance = bal);
            } else if (span.centerX() >= amountZoneStartX && AMOUNT_PATTERN.matcher(text).matches()) {
                row.amountSpans.add(span);
            } else if (columns.chqSpan != null
                    && span.centerX() >= columns.chqZoneStartX()
                    && span.centerX() < amountZoneStartX
                    && !text.contains("/")) {
                // Exclude slash-delimited text in case a wide narration slightly spills toward CHQ.NO.
                row.chqNo = text;
            } else {
                row.narrationLines.add(text);
            }
        }
    }

    private Double finalizeRow(
            RowAccumulator row,
            TableColumns columns,
            Double previousBalance,
            List<NormalizedTransaction> out
    ) {
        if (row.amountSpans.isEmpty()) {
            log.warn("Skipping BoB row on {} with missing amount. Narration: {}", row.date, row.narration());
            return row.balance != null ? row.balance : previousBalance;
        }

        PdfUtil.PdfTextSpan amountSpan = row.amountSpans.get(0);
        double amount = Math.abs(ParseUtil.parseAmount(amountSpan.text()));
        TxnDirection direction = resolveDirection(amountSpan, amount, previousBalance, row.balance, columns);

        String narration = row.narration();
        NarrationParseResult narrationResult = parseNarrationSafely(narration, row.chqNo);

        LocalDateTime datetime = narrationResult.getTransactionTime() != null
                ? LocalDateTime.of(row.date, narrationResult.getTransactionTime())
                : row.date.atStartOfDay();
        LocalDateTime now = LocalDateTime.now();

        String bankReference = narrationResult.getBankReference() != null
                ? narrationResult.getBankReference()
                : row.chqNo;

        // Leave type and category null at parse time for account statements; mapping/review sets them later
        NormalizedTransaction txn = NormalizedTransaction.builder()
                .datetime(datetime)
                .valueDatetime(datetime)
                .amount(amount)
                .direction(direction)
                .mode(narrationResult.getTxnMode())
                .counterpartyId(narrationResult.getCounterpartyId())
                .counterparty(narrationResult.getCounterparty())
                .counterpartyType(narrationResult.getCounterpartyType())
                .userComment(narrationResult.getUserComment())
                .bankReference(bankReference)
                .reviewStatus(TxnReviewStatus.PENDING)
                .rawTxn(row.toRawString(amountSpan.text()))
                .createdAt(now)
                .updatedAt(now)
                .build();

        out.add(txn);
        return row.balance != null ? row.balance : previousBalance;
    }

    private TxnDirection resolveDirection(
            PdfUtil.PdfTextSpan amountSpan,
            double amount,
            Double previousBalance,
            Double currentBalance,
            TableColumns columns
    ) {
        // Numbers are right-aligned under WITHDRAWAL (DR) or DEPOSIT (CR), so compare trailing X-edges
        float distWithdrawal = Math.abs(amountSpan.endX() - columns.withdrawalSpan.endX());
        float distDeposit = Math.abs(amountSpan.endX() - columns.depositSpan.endX());
        TxnDirection coordinateDirection = distWithdrawal <= distDeposit ? TxnDirection.DEBIT : TxnDirection.CREDIT;

        // Cross-check against running balance when available to guard against subtle column shifts
        if (previousBalance != null && currentBalance != null && amount > 0) {
            boolean matchesDebit = Math.abs((previousBalance - amount) - currentBalance) <= BALANCE_TOLERANCE;
            boolean matchesCredit = Math.abs((previousBalance + amount) - currentBalance) <= BALANCE_TOLERANCE;

            if (matchesDebit && !matchesCredit) {
                if (coordinateDirection != TxnDirection.DEBIT) {
                    log.debug("Running balance overrides coordinate direction to DEBIT ({} - {} = {})",
                            previousBalance, amount, currentBalance);
                }
                return TxnDirection.DEBIT;
            }
            if (matchesCredit && !matchesDebit) {
                if (coordinateDirection != TxnDirection.CREDIT) {
                    log.debug("Running balance overrides coordinate direction to CREDIT ({} + {} = {})",
                            previousBalance, amount, currentBalance);
                }
                return TxnDirection.CREDIT;
            }
        }

        return coordinateDirection;
    }

    private NarrationParseResult parseNarrationSafely(String narration, String chqNo) {
        if (narration == null || narration.isBlank()) {
            return NarrationParseResult.builder()
                    .bankReference(chqNo)
                    .build();
        }

        String trimmed = narration.trim();
        for (BobNarrationParser parser : narrationParsers) {
            if (parser.canParse(trimmed)) {
                try {
                    return parser.parse(trimmed);
                } catch (Exception e) {
                    log.warn("Failed to parse BoB narration using {}: {}. Falling back to raw narration.",
                            parser.getClass().getSimpleName(), e.getMessage());
                    break;
                }
            }
        }

        return NarrationParseResult.builder()
                .txnMode(inferModeFromNarration(trimmed))
                .counterparty(trimmed)
                .bankReference(chqNo)
                .build();
    }

    private TxnMode inferModeFromNarration(String narration) {
        String upper = narration.toUpperCase(Locale.ROOT);
        if (upper.startsWith("UPI/") || upper.startsWith("UPI-")) {
            return TxnMode.UPI;
        }
        if (upper.startsWith("IMPS/") || upper.startsWith("IMPS-")) {
            return TxnMode.IMPS;
        }
        if (upper.startsWith("NEFT") || upper.startsWith("RTGS")) {
            return TxnMode.FT;
        }
        if (upper.startsWith("ACH") || upper.startsWith("ECS")) {
            return TxnMode.TP;
        }
        return null;
    }

    private boolean isTableExitLine(PdfUtil.PdfLine line) {
        String joined = joinLineSpans(line).toLowerCase(Locale.ROOT);
        if (PAGE_MARKER_PATTERN.matcher(joined).matches()) {
            return true;
        }
        for (String prefix : END_OF_TABLE_PREFIXES) {
            if (joined.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private boolean isBalanceSummaryRow(PdfUtil.PdfLine line) {
        return isOpeningBalanceRow(line) || isClosingBalanceRow(line);
    }

    private boolean isOpeningBalanceRow(PdfUtil.PdfLine line) {
        return containsText(line, "opening balance");
    }

    private boolean isClosingBalanceRow(PdfUtil.PdfLine line) {
        return containsText(line, "closing balance");
    }

    private boolean containsText(PdfUtil.PdfLine line, String needleLower) {
        for (PdfUtil.PdfTextSpan span : line.spans()) {
            if (span.text().toLowerCase(Locale.ROOT).contains(needleLower)) {
                return true;
            }
        }
        return false;
    }

    private Optional<Double> extractBalanceFromSummaryRow(PdfUtil.PdfLine line, TableColumns columns) {
        for (PdfUtil.PdfTextSpan span : line.spans()) {
            if (span.centerX() >= columns.balanceZoneStartX()) {
                Optional<Double> bal = parseBalanceText(span.text());
                if (bal.isPresent()) {
                    return bal;
                }
            }
        }
        return Optional.empty();
    }

    private Optional<Double> parseBalanceText(String text) {
        Matcher matcher = BALANCE_PATTERN.matcher(text.trim());
        if (!matcher.matches()) {
            return Optional.empty();
        }
        double value = ParseUtil.parseAmount(matcher.group(1));
        String drCr = matcher.group(2);
        if ("dr".equalsIgnoreCase(drCr)) {
            value = -Math.abs(value);
        }
        return Optional.of(value);
    }

    private String joinLineSpans(PdfUtil.PdfLine line) {
        StringBuilder sb = new StringBuilder();
        for (PdfUtil.PdfTextSpan span : line.spans()) {
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(span.text());
        }
        return sb.toString().trim();
    }

    /**
     * Rejoins wrapped narration fragments inside BoB's fixed-width {@code NARRATION} cell.
     * Mid-token wraps (such as {@code ...@} + {@code yescred/} or {@code .../alice.doe} + {@code 123@ybl})
     * join without a space, while multi-word trailing comments join with a space.
     */
    static String joinWrappedNarration(List<String> lines) {
        if (lines == null || lines.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(lines.get(0).trim());
        for (int i = 1; i < lines.size(); i++) {
            String next = lines.get(i).trim();
            if (next.isEmpty()) {
                continue;
            }
            String current = sb.toString();
            if (needsSpaceBeforeContinuation(current)) {
                sb.append(' ');
            }
            sb.append(next);
        }
        return sb.toString();
    }

    private static boolean needsSpaceBeforeContinuation(String current) {
        if (current.isEmpty()) {
            return false;
        }
        char lastChar = current.charAt(current.length() - 1);
        // Delimiters/punctuation at line end indicate a mid-token wrap rather than a word boundary
        if (lastChar == '/' || lastChar == '@' || lastChar == '-' || lastChar == '.' || lastChar == '_') {
            return false;
        }
        // Only insert a space when the current segment already contains multi-word comment text
        int lastSlash = current.lastIndexOf('/');
        String trailingSegment = lastSlash >= 0 ? current.substring(lastSlash + 1) : current;
        return trailingSegment.contains(" ");
    }

    private record TableColumns(
            PdfUtil.PdfTextSpan dateSpan,
            PdfUtil.PdfTextSpan narrationSpan,
            PdfUtil.PdfTextSpan chqSpan,
            PdfUtil.PdfTextSpan withdrawalSpan,
            PdfUtil.PdfTextSpan depositSpan,
            PdfUtil.PdfTextSpan balanceSpan
    ) {
        float dateZoneEndX() {
            // Anchor to DATE header's right edge (+15pt tolerance) rather than midpoint to NARRATION header,
            // because NARRATION header is centered (~x=185) while NARRATION cell text starts much further left (~x=95)
            return dateSpan.endX() + 15.0f;
        }

        float chqZoneStartX() {
            return chqSpan != null ? (narrationSpan.endX() + chqSpan.startX()) / 2.0f : amountZoneStartX();
        }

        float amountZoneStartX() {
            return chqSpan != null
                    ? (chqSpan.endX() + withdrawalSpan.startX()) / 2.0f
                    : withdrawalSpan.startX() - 25.0f;
        }

        float balanceZoneStartX() {
            return (depositSpan.endX() + balanceSpan.startX()) / 2.0f;
        }
    }

    private record TableEntry(
            PdfUtil.PdfLine line,
            TableColumns columns,
            boolean hasDate,
            boolean opening,
            boolean closing
    ) { }

    private static final class RowAccumulator {
        private final LocalDate date;
        private final TableColumns columns;
        private final Double openingBalance;
        private final boolean closing;
        private final List<String> narrationLines = new ArrayList<>();
        private final List<PdfUtil.PdfTextSpan> amountSpans = new ArrayList<>();
        private String chqNo;
        private Double balance;

        private RowAccumulator(LocalDate date, TableColumns columns) {
            this.date = date;
            this.columns = columns;
            this.openingBalance = null;
            this.closing = false;
        }

        private RowAccumulator(Double openingBalance, boolean closing) {
            this.date = null;
            this.columns = null;
            this.openingBalance = openingBalance;
            this.closing = closing;
        }

        private static RowAccumulator openingBalance(Double openingBalance) {
            return new RowAccumulator(openingBalance, false);
        }

        private static RowAccumulator closingBalance() {
            return new RowAccumulator(null, true);
        }

        private boolean isSummary() {
            return date == null;
        }

        private String narration() {
            return joinWrappedNarration(narrationLines);
        }

        private String toRawString(String amountText) {
            return date + " | " + narration() + " | " + amountText
                    + (balance != null ? " | " + balance : "");
        }
    }
}
