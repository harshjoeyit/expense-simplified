package io.github.harshjoeyit.cli.command;

import io.github.harshjoeyit.core.model.NormalizedTransaction;
import io.github.harshjoeyit.split.model.SplitPostResult;
import io.github.harshjoeyit.split.model.TransactionSplit;
import io.github.harshjoeyit.split.service.SplitService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.shell.command.annotation.Command;
import org.springframework.shell.command.annotation.Option;
import org.springframework.shell.table.ArrayTableModel;
import org.springframework.shell.table.BorderStyle;
import org.springframework.shell.table.TableBuilder;
import org.springframework.shell.table.TableModel;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Slf4j
@Command(group = "Split Commands")
public class SplitCommands {

    private final SplitService splitService;

    public SplitCommands(SplitService splitService) {
        this.splitService = splitService;
    }

    @Command(
            command = "split-post",
            alias = "split-mark-posted",
            description = "Mark split(s) as POSTED (recorded in Splitwise) using comma-separated Split IDs (e.g. split-post 1,2,3)"
    )
    public String splitPost(
            @Option(longNames = "ids", shortNames = 'i', description = "Comma-separated Split IDs (e.g. 1,2,3)", required = true) String ids
    ) {
        return handleMarkPosted(ids);
    }

    @Command(
            command = "split",
            alias = "splits",
            description = "View expense splits"
    )
    public String split(
            @Option(longNames = "limit", shortNames = 'n', defaultValue = "10", description = "Maximum number of splits to display") int limit,
            @Option(longNames = "statement", shortNames = 's', description = "Filter splits by statement ID") Long statementId,
            @Option(longNames = "all", shortNames = 'a', description = "Show all splits including POSTED (default shows only PENDING)") boolean showAll,
            @Option(longNames = "mark-posted", description = "Deprecated: use 'split-post <ids>' instead") String markPosted
    ) {
        if (markPosted != null) {
            return splitPost(markPosted);
        }

        List<TransactionSplit> splits = splitService.getSplits(statementId, showAll, limit);

        if (splits.isEmpty()) {
            return showAll ? "No splits found." : "No pending splits found.";
        }

        return renderSplitsTable(splits);
    }

    private String renderSplitsTable(List<TransactionSplit> splits) {
        String[][] data = new String[splits.size() + 1][11];
        data[0] = new String[]{
                "Split ID", "Txn ID", "Date", "Counterparty", "Txn Total (₹)", "My Share (₹)",
                "Friend", "Split Amt (₹)", "Strategy", "Status", "Comment"
        };

        for (int i = 0; i < splits.size(); i++) {
            TransactionSplit split = splits.get(i);
            Optional<NormalizedTransaction> optTxn = splitService.getTransaction(split.transactionId());

            String dateStr = optTxn.map(t -> formatDate(t.getDatetime()))
                    .orElseGet(() -> split.createdAt() != null ? formatDate(split.createdAt()) : "-");

            String rawCounterparty = optTxn.map(NormalizedTransaction::getCounterparty).orElse("-");
            String counterparty = truncate(rawCounterparty, 32);

            String txnTotal = optTxn.map(t -> String.format(Locale.ROOT, "₹%.2f", t.getAmount())).orElse("-");
            String myShare = optTxn.map(t -> String.format(Locale.ROOT, "₹%.2f", t.getMyShare())).orElse("-");

            String comment = optTxn.map(t -> {
                if (t.getReviewRemarks() != null && !t.getReviewRemarks().isBlank()) {
                    return t.getReviewRemarks();
                }
                if (t.getUserComment() != null && !t.getUserComment().isBlank()) {
                    return t.getUserComment();
                }
                return "-";
            }).orElse("-");
            String truncatedComment = truncate(comment, 32);

            data[i + 1] = new String[]{
                    split.id() != null ? split.id().toString() : "-",
                    split.transactionId() != null ? split.transactionId().toString() : "-",
                    dateStr,
                    counterparty,
                    txnTotal,
                    myShare,
                    split.friendName(),
                    String.format(Locale.ROOT, "₹%.2f", split.amount()),
                    split.strategy() != null ? split.strategy().name() : "-",
                    split.status() != null ? split.status().name() : "-",
                    truncatedComment
            };
        }

        TableModel model = new ArrayTableModel(data);
        TableBuilder tableBuilder = new TableBuilder(model);
        tableBuilder.addFullBorder(BorderStyle.fancy_light);

        return String.format("%nSplits (%d shown):%n%s%n",
                splits.size(), tableBuilder.build().render(180));
    }

    private String truncate(String text, int maxLength) {
        if (text == null || text.isBlank()) {
            return "-";
        }
        String clean = text.trim();
        if (clean.length() <= maxLength) {
            return clean;
        }
        return clean.substring(0, maxLength - 1) + "…";
    }

    private String handleMarkPosted(String input) {
        List<Long> splitIds;
        try {
            splitIds = parseSplitIds(input);
        } catch (IllegalArgumentException e) {
            return "⚠ " + e.getMessage() + " No splits were modified.";
        }

        List<SplitPostResult> postResults = splitService.markSplitsAsPosted(splitIds);
        List<String> outputLines = new ArrayList<>();
        for (SplitPostResult result : postResults) {
            switch (result.status()) {
                case NOT_FOUND -> outputLines.add(String.format("⚠ Split not found with ID: %d", result.splitId()));
                case ALREADY_POSTED -> outputLines.add(String.format("⚠ Split %d (%s owes ₹%.2f) is already marked as POSTED",
                        result.splitId(), result.split().friendName(), result.split().amount()));
                case SUCCESS -> outputLines.add(String.format("✓ Split %d (%s owes ₹%.2f) marked as POSTED",
                        result.splitId(), result.split().friendName(), result.split().amount()));
            }
        }
        return String.join("\n", outputLines);
    }

    private List<Long> parseSplitIds(String input) {
        if (input == null || input.isBlank()) {
            throw new IllegalArgumentException("No split IDs provided.");
        }

        String[] parts = input.split(",");
        Set<Long> ids = new LinkedHashSet<>();

        for (String part : parts) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (!trimmed.matches("^[0-9]+$")) {
                throw new IllegalArgumentException(String.format(
                        "Invalid split ID '%s'. Expected comma-separated positive integers (e.g. --mark-posted 1,2,3).",
                        trimmed));
            }
            try {
                long id = Long.parseLong(trimmed);
                if (id <= 0) {
                    throw new IllegalArgumentException(String.format(
                            "Invalid split ID '%d'. Split IDs must be positive numbers.", id));
                }
                ids.add(id);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(String.format("Split ID '%s' is too large.", trimmed));
            }
        }

        if (ids.isEmpty()) {
            throw new IllegalArgumentException("No valid split IDs provided.");
        }

        return new ArrayList<>(ids);
    }

    private String formatDate(LocalDateTime dateTime) {
        if (dateTime == null) {
            return "-";
        }
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("d MMM (E)", Locale.ENGLISH);
        return dateTime.format(formatter);
    }
}
