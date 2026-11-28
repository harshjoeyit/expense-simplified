package io.github.harshjoeyit.cli.command;

import io.github.harshjoeyit.cli.helper.SplitPromptHelper;
import io.github.harshjoeyit.cli.helper.TerminalPromptHelper;
import io.github.harshjoeyit.core.model.NormalizedTransaction;
import io.github.harshjoeyit.core.parse.model.TxnDirection;
import io.github.harshjoeyit.split.model.SplitPostResult;
import io.github.harshjoeyit.split.model.TransactionSplit;
import io.github.harshjoeyit.split.service.SplitService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ResourceLoader;
import org.springframework.shell.command.annotation.Command;
import org.springframework.shell.command.annotation.Option;
import org.springframework.shell.component.support.SelectorItem;
import org.springframework.shell.standard.AbstractShellComponent;
import org.springframework.shell.style.TemplateExecutor;
import org.springframework.shell.table.ArrayTableModel;
import org.springframework.shell.table.BorderStyle;
import org.springframework.shell.table.TableBuilder;
import org.springframework.shell.table.TableModel;

import java.io.PrintWriter;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Slf4j
@Command(group = "Split Commands")
public class SplitCommands extends AbstractShellComponent {

    private final SplitService splitService;
    private final SplitPromptHelper splitPromptHelper;
    private final TerminalPromptHelper promptHelper;

    public SplitCommands(
            SplitService splitService,
            SplitPromptHelper splitPromptHelper,
            TerminalPromptHelper promptHelper) {
        this.splitService = splitService;
        this.splitPromptHelper = splitPromptHelper;
        this.promptHelper = promptHelper;
    }

    @Command(
            command = "split-create",
            alias = "split-txn",
            description = "Split a transaction interactively by Transaction ID"
    )
    public void splitCreate(
            @Option(longNames = "txn-id", shortNames = 't', description = "Transaction ID to split", required = true) Long txnId
    ) {
        PrintWriter writer = getTerminal().writer();
        Optional<NormalizedTransaction> optTxn = splitService.getTransaction(txnId);
        if (optTxn.isEmpty()) {
            writer.println("⚠ Transaction not found with ID: " + txnId);
            getTerminal().flush();
            return;
        }

        NormalizedTransaction txn = optTxn.get();
        if (txn.getDirection() == TxnDirection.CREDIT) {
            writer.println("⚠ Cannot split income/credit transaction");
            getTerminal().flush();
            return;
        }

        List<TransactionSplit> existingSplits = splitService.getSplitsForTransaction(txnId);
        if (!existingSplits.isEmpty()) {
            writer.println(String.format("ℹ Note: Transaction %d has %d existing split(s). Splitting again will replace them.",
                    txnId, existingSplits.size()));
            getTerminal().flush();

            List<SelectorItem<String>> confirmOptions = List.of(
                    SelectorItem.of("No, cancel", "N"),
                    SelectorItem.of("Yes, proceed", "Y")
            );
            Optional<String> confirm = promptHelper.promptSelectSingleItem(
                    "Do you want to proceed?",
                    confirmOptions,
                    2,
                    getTerminal(),
                    safeGetResourceLoader(),
                    safeGetTemplateExecutor()
            );

            if (confirm.isEmpty() || !"Y".equals(confirm.get())) {
                writer.println("Split cancelled.");
                getTerminal().flush();
                return;
            }
        }

        String dir = txn.getDirection() == TxnDirection.CREDIT ? "Cr" : "Dr";
        String shareInfo = (txn.getMyShare() != null && !Objects.equals(txn.getMyShare(), txn.getAmount()))
                ? String.format(" | My Share: ₹%.2f", txn.getMyShare())
                : "";
        String mode = txn.getMode() != null ? txn.getMode().name() : "-";
        String counterpartyName = (txn.getCounterparty() != null && !txn.getCounterparty().isBlank())
                ? txn.getCounterparty()
                : "-";
        String counterparty = (txn.getCounterpartyId() != null && !txn.getCounterpartyId().isBlank())
                ? counterpartyName + " (" + txn.getCounterpartyId() + ")"
                : counterpartyName;
        String comment = (txn.getUserComment() != null && !txn.getUserComment().isBlank())
                ? txn.getUserComment()
                : "-";
        String type = txn.getType() != null ? txn.getType().name() : "-";

        writer.println(String.format("Splitting transaction %d: %s | %s | ₹%.2f (%s%s) | %s | %s | %s",
                txn.getId(),
                formatDate(txn.getDatetime()),
                mode,
                txn.getAmount(),
                dir,
                shareInfo,
                counterparty,
                comment,
                type));
        getTerminal().flush();

        splitPromptHelper.promptSplit(txn, getTerminal(), safeGetResourceLoader(), safeGetTemplateExecutor());
    }

    private ResourceLoader safeGetResourceLoader() {
        try {
            return getResourceLoader();
        } catch (Exception e) {
            return null;
        }
    }

    private TemplateExecutor safeGetTemplateExecutor() {
        try {
            return getTemplateExecutor();
        } catch (Exception e) {
            return null;
        }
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
            command = "split-view",
            description = "View expense splits"
    )
    public String splitView(
            @Option(longNames = "limit", shortNames = 'n', defaultValue = "10", description = "Maximum number of splits to display") int limit,
            @Option(longNames = "statement", shortNames = 's', description = "Filter splits by statement ID") Long statementId,
            @Option(longNames = "all", shortNames = 'a', description = "Show all splits including POSTED (default shows only PENDING)") boolean showAll
    ) {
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
