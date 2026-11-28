package io.github.harshjoeyit.cli.command;

import io.github.harshjoeyit.core.dedup.DeduplicationResult;
import io.github.harshjoeyit.core.dedup.StatementOverlapSummary;
import io.github.harshjoeyit.core.exception.DuplicateMappingRuleException;
import io.github.harshjoeyit.core.exception.InvalidMappingRule;
import io.github.harshjoeyit.core.exception.InvalidStatementId;
import io.github.harshjoeyit.core.exception.InvalidTransactionId;
import io.github.harshjoeyit.core.mapping.model.MappingRule;
import io.github.harshjoeyit.core.model.*;
import io.github.harshjoeyit.core.parse.model.TxnDirection;
import io.github.harshjoeyit.core.parse.model.TxnType;
import io.github.harshjoeyit.enrichment.model.EnrichmentStatus;
import io.github.harshjoeyit.enrichment.model.TransactionItem;
import io.github.harshjoeyit.enrichment.parser.EmailParserUtils;
import io.github.harshjoeyit.enrichment.service.EnrichmentService;
import io.github.harshjoeyit.export.model.CsvExportInput;
import io.github.harshjoeyit.export.model.CsvExportResult;
import io.github.harshjoeyit.export.model.ExportExclusionReason;
import io.github.harshjoeyit.export.model.ExportPreflightResult;
import io.github.harshjoeyit.export.service.CsvExportService;
import io.github.harshjoeyit.model.StatementImportResult;
import io.github.harshjoeyit.service.InstrumentService;
import io.github.harshjoeyit.service.ReviewService;
import io.github.harshjoeyit.service.StatementService;
import io.github.harshjoeyit.split.InvalidSplitException;
import io.github.harshjoeyit.split.model.Friend;
import io.github.harshjoeyit.split.model.SplitInput;
import io.github.harshjoeyit.split.model.SplitResult;
import io.github.harshjoeyit.split.model.SplitStrategy;
import io.github.harshjoeyit.split.model.TransactionSplit;
import io.github.harshjoeyit.split.service.FriendService;
import io.github.harshjoeyit.split.service.SplitService;
import lombok.extern.slf4j.Slf4j;
import org.jline.keymap.BindingReader;
import org.jline.keymap.KeyMap;
import org.jline.terminal.Attributes;
import org.jline.terminal.Terminal;
import org.jline.utils.InfoCmp;
import org.springframework.shell.command.annotation.Command;
import org.springframework.shell.command.annotation.Option;
import org.springframework.shell.component.MultiItemSelector;
import org.springframework.shell.component.SingleItemSelector;
import org.springframework.shell.component.StringInput;
import org.springframework.shell.component.support.SelectorItem;
import org.springframework.shell.standard.AbstractShellComponent;
import org.springframework.shell.table.ArrayTableModel;
import org.springframework.shell.table.BorderStyle;
import org.springframework.shell.table.TableBuilder;
import org.springframework.shell.table.TableModel;

import java.io.*;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;

import static java.util.stream.Collectors.toMap;

@Slf4j
@Command(group = "Statement Parsing Commands")
public class StatementCommands extends AbstractShellComponent {

    private final StatementService statementService;
    private final InstrumentService instrumentService;
    private final ReviewService reviewService;
    private final CsvExportService csvExportService;
    private final SplitService splitService;
    private final FriendService friendService;
    private final EnrichmentService enrichmentService;

    public StatementCommands(
            StatementService statementService,
            InstrumentService instrumentService,
            ReviewService reviewService,
            CsvExportService csvExportService,
            SplitService splitService,
            FriendService friendService,
            EnrichmentService enrichmentService) {
        this.statementService = statementService;
        this.instrumentService = instrumentService;
        this.reviewService = reviewService;
        this.csvExportService = csvExportService;
        this.splitService = splitService;
        this.friendService = friendService;
        this.enrichmentService = enrichmentService;
    }

    @Command(
            command = "statements",
            description = "View uploaded statements (most recent first)"
    )
    public String listStatements(
            @Option(longNames = "limit", shortNames = 'n', defaultValue = "3", description = "Max statements to display (default: 3)") int limit
    ) {
        List<StatementService.StatementSummary> summaries = statementService.getStatementSummaries(limit);

        if (summaries.isEmpty()) {
            return "No statements found. Use 'parse' command to import a statement.";
        }

        return renderStatementsTable(summaries);
    }

    @Command(
            command = "parse",
            description = "Parse statement"
    )
    public String parse(
            @Option(longNames = "file", shortNames = 'f', required = true, description = "Absolute path to statement file: /Users/tminus1/Downloads/statement.csv") File file,
            @Option(longNames = "instrument", shortNames = 'i', required = true, description = "Instrument: Banks account, credit card identifier") String instrumentId
    ) {
        // Validate if file exists
        if (!file.exists() || !file.isFile()) {
            return "Error: File not found: " + file.getAbsolutePath();
        }

        // Determine file type
        if (isPdf(file)) {
            return "Invalid file format. PDF is not supported yet";
        }

        // Determine file statementType
        Optional<StatementType> statementType = instrumentService.getStatementType(instrumentId);
        if (statementType.isEmpty()) {
            return String.format("Error: Unknown instrument '%s'. Please check your configured instruments", instrumentId);
        }
        log.info("Using statement type: {}", statementType);

        try {
            StatementImportResult statementImportResult = statementService.importStatement(
                    file, FileType.DELIMITED, statementType.get(), instrumentId);

            DeduplicationResult dedupResult = statementImportResult.dedupResult();

            // Cross-Instrument Collision
            if (dedupResult != null && dedupResult.hasCrossInstrumentCollision()) {
                return String.format("%n⚠️  Cross-Instrument Collision Detected!%n"
                                + "All transactions in this file already exist under instrument '%s'.%n"
                                + "Selected instrument: '%s'.%n"
                                + "Statement was not saved. Please verify the instrument.%n",
                        dedupResult.crossInstrumentCollision(), instrumentId);
            }

            // 100% Duplicate Statement
            if (dedupResult != null && dedupResult.isFullDuplicate()) {
                StringBuilder sb = new StringBuilder();
                sb.append(String.format("%n⚠️  Duplicate Statement: All %d transactions have already been imported!%n",
                        dedupResult.duplicates().size()));
                if (dedupResult.statementSummaries() != null && !dedupResult.statementSummaries().isEmpty()) {
                    sb.append(renderDuplicatesTable(dedupResult.statementSummaries())).append("\n");
                }
                sb.append("Statement was not saved. No new transactions to import.\n");
                return sb.toString();
            }

            // No new transactions. Partial duplicates or statement had no transactions at all
            if (statementImportResult.newTransactions().isEmpty()) {
                return "No transactions found in " + file.getName();
            }

            int dupCount = dedupResult != null && dedupResult.duplicates() != null ? dedupResult.duplicates().size() : 0;
            int newCount = statementImportResult.newTransactions().size();
            int totalInFile = dupCount + newCount;

            StringBuilder sb = new StringBuilder();
            if (dupCount > 0) {
                sb.append(String.format("%nTransactions Summary:%n"
                                + "  • Total in file: %d%n"
                                + "  • Duplicates skipped: %d (already recorded in database)%n"
                                + "  • New transactions imported: %d%n%n",
                        totalInFile, dupCount, newCount));
                if (dedupResult.statementSummaries() != null && !dedupResult.statementSummaries().isEmpty()) {
                    sb.append(renderDuplicatesTable(dedupResult.statementSummaries())).append("\n");
                }
            }

            // render new transactions
            sb.append(renderTable(statementImportResult.newTransactions(), file.getName(), statementType.get(), totalInFile, dupCount));

            // Trigger asynchronous email enrichment for new statement
            if (statementImportResult.statement() != null && statementImportResult.statement().id() != null) {
                enrichmentService.enrichStatementAsync(statementImportResult.statement().id());
            }

            return sb.toString();
        } catch (Exception e) {
            log.error("Error parsing statement", e);
            return "Error parsing statement: " + e.getMessage();
        }
    }

    @Command(
            command = "review",
            description = "Manually review transactions to update category, type, remarks, etc"
    )
    public void review(
            @Option(longNames = "statement", shortNames = 's', description = "Statement ID (Ex - 1)") Long statementId
    ) {
        PrintWriter writer = getTerminal().writer();
        try {
            Statement statement = reviewService.findStatementOrDefaultToLatest(statementId)
                    .orElseThrow(() -> new NoSuchElementException("Statement not found"));
            Long effectiveStatementId = statement.id();

            handleEnrichmentStatusCheck(effectiveStatementId, writer);

            // Cross-statement rule enrichment check: re-evaluate pending transactions against latest mapping rules
            int autoResolvedPending = reviewService.autoResolvePendingTransactionsWithRules(effectiveStatementId);
            if (autoResolvedPending > 0) {
                writer.println(String.format("✓ Per new mapping rules, %d transaction(s) got auto-resolved for this statement.",
                        autoResolvedPending));
                writer.flush();
            }

            List<NormalizedTransaction> transactions = new ArrayList<>(reviewService.findPendingReviewTransaction(effectiveStatementId));

            if (transactions.isEmpty()) {
                writer.println("All transactions are reviewed.");
                getTerminal().flush();
                return;
            }

            BindingReader bindingReader = new BindingReader(getTerminal().reader());
            KeyMap<ReviewNavAction> keyMap = buildReviewKeyMap();

            List<SelectorItem<String>> txnCategoryOptions = Arrays.stream(TxnCategory.values())
                    .map(txnCategory -> SelectorItem.of(txnCategory.name(), txnCategory.name()))
                    .toList();

            int i = 0;
            while (i < transactions.size()) {
                // Load the transaction from database again, so that in-memory copy is not adrift from database
                // and CLI always reflects latest persisted transaction and
                Long currentTxnId = transactions.get(i).getId();
                NormalizedTransaction txn = reviewService.getTransaction(currentTxnId)
                        .orElse(transactions.get(i));
                transactions.set(i, txn);

                // If this transaction was already auto-resolved by a rule, notify and auto-skip!
                if (txn.getReviewStatus() == TxnReviewStatus.AUTO_REVIEWED) {
                    printAutoReviewedSkip(writer, "⏩", i, transactions.size(), txn);
                    i++;
                    continue;
                }

                List<SelectorItem<String>> txnTypeOptions = buildTxnTypeOptions(txn.getDirection());

                String dir = txn.getDirection() == TxnDirection.CREDIT ? "Cr" : "Dr";

                String counterpartyName = (txn.getCounterparty() != null && !txn.getCounterparty().isBlank())
                        ? txn.getCounterparty()
                        : "-";
                String counterparty = (txn.getCounterpartyId() != null && !txn.getCounterpartyId().isBlank())
                        ? counterpartyName + " (" + txn.getCounterpartyId() + ")"
                        : counterpartyName;

                String comment = (txn.getUserComment() != null && !txn.getUserComment().isBlank())
                        ? txn.getUserComment()
                        : "-";

                String shareInfo = (txn.getMyShare() != null && !Objects.equals(txn.getMyShare(), txn.getAmount()))
                        ? String.format(" | My Share: ₹%.2f", txn.getMyShare())
                        : "";

                // Show transaction snapshot
                writer.println(String.format("%n[%d/%d] %s | %s | ₹%.2f (%s%s) | %s | %s | %s",
                        i + 1, transactions.size(), readFriendlyDateTime(txn.getDatetime()), txn.getMode(),
                        txn.getAmount(), dir, shareInfo, counterparty, comment, txn.getType()));

                // Display enriched order items as bullet points if present
                List<TransactionItem> items = enrichmentService.getItemsForTransaction(currentTxnId);
                for (TransactionItem item : items) {
                    String qty = item.quantity() > 1 ? item.quantity() + "x " : "";
                    String itemDesc = (item.outletName() != null && !item.outletName().isBlank()
                            && !item.outletName().equalsIgnoreCase(item.itemName()))
                            ? item.outletName() + ": " + item.itemName()
                            : item.itemName();
                    String truncatedDesc = EmailParserUtils.truncate(itemDesc, 45);
                    String priceStr = item.totalPrice() > 0 ? String.format(" | ₹%.2f", item.totalPrice()) : "";
                    writer.println(String.format("    - %s%s%s", qty, truncatedDesc, priceStr));
                }

                // Tooltip for user
                writer.println("[c] Categorize  [s] Split  [r] Save Rule  [n/→] Next  [p/←] Prev  [q] Quit");
                writer.flush();

                // read navigation input
                ReviewNavAction action = readNavAction(bindingReader, keyMap);

                if (action == ReviewNavAction.QUIT) {
                    writer.println("✓ Progress saved");
                    writer.flush();
                    break;
                }

                if (action == ReviewNavAction.NEXT) {
                    writer.println("Skip to next");
                    writer.flush();
                    i++;
                    continue;
                }

                if (action == ReviewNavAction.PREV) {
                    if (i == 0) {
                        writer.println("Already at the first transaction");
                        writer.flush();
                        continue;
                    }

                    writer.println("Skip to previous");
                    writer.flush();

                    int target = i - 1;
                    while (target >= 0) {
                        Long prevTxnId = transactions.get(target).getId();
                        NormalizedTransaction prevTxn = reviewService.getTransaction(prevTxnId)
                                .orElse(transactions.get(target));
                        transactions.set(target, prevTxn);

                        if (prevTxn.getReviewStatus() == TxnReviewStatus.AUTO_REVIEWED) {
                            printAutoReviewedSkip(writer, "⏪", target, transactions.size(), prevTxn);
                            target--;
                        } else {
                            break;
                        }
                    }

                    if (target >= 0) {
                        i = target;
                    } else {
                        writer.println("Already at the first pending transaction");
                        writer.flush();
                    }
                    continue;
                }

                if (action == ReviewNavAction.SPLIT) {
                    promptSplit(txn);
                    continue; // stay on current transaction
                }

                if (action == ReviewNavAction.RULE) {
                    boolean resolved = promptRule(txn, txnTypeOptions, txnCategoryOptions);
                    if (resolved) {
                        i++; // advance to next transaction
                    }
                    continue;
                }

                if (action == ReviewNavAction.CATEGORIZE) {
                    // Re-categorization protection: warn/confirm if already resolved
                    if (txn.getReviewStatus() != null && txn.getReviewStatus() != TxnReviewStatus.PENDING) {
                        String existingDesc = txn.getType() + (txn.getCategory() != null ? " / " + txn.getCategory() : "");
                        List<SelectorItem<String>> confirmOptions = List.of(
                                SelectorItem.of("No, keep existing (" + existingDesc + ")", "N"),
                                SelectorItem.of("Yes, re-categorize", "Y")
                        );
                        Optional<String> confirm = promptSelectSingleItem("Transaction already resolved. Re-categorize?", confirmOptions, 2);
                        if (confirm.isEmpty() || !"Y".equals(confirm.get())) {
                            writer.println("Re-categorization cancelled");
                            writer.flush();
                            continue;
                        }
                    }

                    TxnType txnType = null;
                    TxnCategory txnCategory = null;
                    String reviewRemarks;

                    // Txn type
                    Optional<String> selectedTxnType = promptSelectSingleItem(
                            "Select type:", txnTypeOptions, 5);
                    if (selectedTxnType.isPresent()) {
                        txnType = TxnType.valueOf(selectedTxnType.get());

                        // Category
                        if (requiresCategory(txnType)) {
                            Optional<String> selectedTxnCategory = promptSelectSingleItem(
                                    "Select category:", txnCategoryOptions, 5);
                            if (selectedTxnCategory.isPresent()) {
                                txnCategory = TxnCategory.valueOf(selectedTxnCategory.get());
                            }
                        }
                    }

                    // Review remarks
                    reviewRemarks = promptString("Review remarks (optional):", null).orElse(null);

                    try {
                        //  Resolve transaction
                        reviewService.resolveTransaction(txn.getId(), txnType, txnCategory, reviewRemarks, null);
                        writer.println("✓ Resolved");
                    } catch (InvalidTransactionId e) {
                        writer.println("⚠ Invalid transaction (skipping): " + e.getMessage());
                        log.warn("Invalid transaction {}", txn.getId(), e);
                    } catch (InvalidStatementId e) {
                        writer.println("⚠ Invalid statement (skipping): " + e.getMessage());
                        log.warn("Invalid statement id {} for {}", txn.getStatementId(), txn.getId(), e);
                    } catch (InvalidMappingRule e) {
                        writer.println("⚠ Invalid mapping rule (skipping): " + e.getMessage());
                        log.warn("Invalid mapping id {}", txn.getId(), e);
                    } catch (UnsupportedOperationException e) {
                        writer.println("⚠ Invalid rule: " + e.getMessage());
                        log.warn("Unsupported operation {}", txn.getId(), e);
                    } catch (Exception e) {
                        writer.println("⚠ Unexpected error: " + e.getMessage());
                        log.warn("Unexpected error {}", txn.getId(), e);
                    } finally {
                        writer.flush();
                        i++; // next transaction
                    }
                }
            }

            if (i == transactions.size()) {
                writer.println("\n✓ Review completed");
            } else  {
                writer.println("\n ⌛ [" + (transactions.size() - i) + "/" + transactions.size() +
                        "] transactions pending to be reviewed");
            }
        } catch (NoSuchElementException e) {
            writer.println("Statement not found. ");
            log.error("Failed to review", e);
        } catch (Exception e) {
            writer.println("Failed to review. Error: " + e.getMessage());
            log.error("Failed to review", e);
        } finally {
            writer.flush();
        }
    }

    @Command(
            command = "export",
            description = "Export reviewed transactions into CSV"
    )
    public String export(
            @Option(longNames = "statement", shortNames = 's', description = "Statement ID (Ex - 1)") Long statementId,
            @Option(longNames = "from", shortNames = 'f', description = "Period start date (YYYY-MM-DD)") LocalDate periodStartDate,
            @Option(longNames = "to", shortNames = 't', description = "Period end date (YYYY-MM-DD)") LocalDate periodEndDate,
            @Option(longNames = "profile", shortNames = 'p', defaultValue = "default", description = "Export profile name (e.g. default, notion)") String profile,
            @Option(longNames = "output-dir", shortNames = 'o', description = "Target directory (default: ./export)") String outputDir,
            @Option(longNames = "yes", shortNames = 'y', defaultValue = "false", description = "Confirm export without prompting when pending transactions exist") boolean yes
    ) {
        if (statementId == null && (periodStartDate == null || periodEndDate == null)) {
            // need at least a statement or time window
            return "Either statement Id or time window [from, to] required";
        }

        CsvExportInput input = CsvExportInput.builder()
                .statementId(statementId)
                .periodStartDate(periodStartDate)
                .periodEndDate(periodEndDate)
                .build();

        try {
            // Preflight check
            ExportPreflightResult preflight = csvExportService.exportPreflight(input);
            if (!yes && preflight.hasExcluded()) {
                Terminal terminal = safeGetTerminal();
                if (terminal != null) {
                    PrintWriter writer = terminal.writer();
                    writer.println(String.format("⚠ Warning: %d pending-review transaction(s) will be excluded from the export.",
                            preflight.excludedCountByReason(ExportExclusionReason.PENDING_REVIEW)));
                    writer.println(String.format("Eligible transactions to export: %d (Total candidates: %d)",
                            preflight.eligibleTxns(), preflight.totalCount()));
                    terminal.flush();
                }

                Optional<String> confirm = promptString("Proceed with export? (y/N):", "N");
                if (confirm.isEmpty() || (!confirm.get().trim().equalsIgnoreCase("y") && !confirm.get().trim().equalsIgnoreCase("yes"))) {
                    return "Export cancelled.";
                }
            }

            // Export
            CsvExportResult exportResult = csvExportService.export(input, profile, outputDir);
            if (exportResult.exportedFiles().isEmpty()) {
                return "No reviewed transactions found to export.";
            }

            StringBuilder sb = new StringBuilder();
            sb.append("✓ Export completed successfully:\n");
            for (Path path : exportResult.exportedFiles()) {
                sb.append("  • ").append(path.getFileName())
                        .append(" (").append(path.toAbsolutePath().normalize()).append(")\n");
            }
            sb.append("\nSummary:\n");
            sb.append("  • Exported: ").append(exportResult.exportedTxns()).append(" transaction(s)\n");
            if (exportResult.hasExcluded()) {
                sb.append("  • Excluded: ").append(exportResult.excludedTxnsCount()).append(" transaction(s)\n");
                for (Map.Entry<ExportExclusionReason, Integer> entry : exportResult.excludedTxns().entrySet()) {
                    sb.append("    - ").append(entry.getKey().getDescription())
                            .append(": ").append(entry.getValue()).append("\n");
                }
            }
            return sb.toString().trim();
        } catch (IllegalArgumentException e) {
            return "Export failed: " + e.getMessage();
        } catch (Exception e) {
            log.error("Export failed", e);
            return "Export failed: " + e.getMessage();
        }
    }

    List<SelectorItem<String>> buildTxnTypeOptions(TxnDirection direction) {
        return TxnType.forDirection(direction).stream()
                .map(txnType -> SelectorItem.of(txnType.name(), txnType.name()))
                .toList();
    }

    private boolean requiresCategory(TxnType txnType) {
        return txnType == TxnType.PURCHASE
                || txnType == TxnType.REFUND;
    }

    private String readFriendlyDateTime(LocalDateTime dateTime) {
        // 'd' = day of month, 'MMM' = short month name, 'E' = short day of the week
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("d MMM (E)", Locale.ENGLISH);
        // Format the date
        String readableDate = dateTime.format(formatter);
        // Output: 14 Aug (Fri)
        return readableDate;
    }

    private void promptSplit(NormalizedTransaction txn) {
        PrintWriter writer = getTerminal().writer();
        if (txn.getDirection().equals(TxnDirection.CREDIT)) {
            writer.println("⚠ Cannot split income/credit transaction");
            getTerminal().flush();
            return;
        }

        List<Friend> friends = friendService.getAllFriends();
        if (friends.isEmpty()) {
            writer.println("⚠ No friends configured. Add friends using 'friend-add' command");
            getTerminal().flush();
            return;
        }

        // Select participants
        List<SelectorItem<Friend>> friendOptions = new ArrayList<>();
        friendOptions.add(SelectorItem.of("Myself", Friend.SELF, true, true));
        for (Friend friend : friends) {
            friendOptions.add(SelectorItem.of(friend.name(), friend));
        }

        List<Friend> selectedFriends = promptSelectMultiItems("Split with (space to toggle): ", friendOptions);
        boolean hasFriendOtherThanSelf = selectedFriends.stream().anyMatch(f -> !f.isSelf());
        if (!hasFriendOtherThanSelf) {
            writer.println("⚠ Need to select at least one friend (other than self) to split");
            getTerminal().flush();
            return;
        }

        if (selectedFriends.size() == 1 && selectedFriends.get(0).equals(Friend.SELF)) {
            writer.println("⚠ Need to select at least one friend to split");
            getTerminal().flush();
            return;
        }
        Map<Friend, Double> valuePerFriend
                = selectedFriends.stream().collect(toMap(Function.identity(), k -> 0.0));

        // select strategy - single
        List<SelectorItem<SplitStrategy>> splitStrategyOptions = new ArrayList<>();
        for (SplitStrategy strategy: SplitStrategy.values()) {
            splitStrategyOptions.add(SelectorItem.of(strategy.name(), strategy));
        }

        Optional<SplitStrategy> optnSelectedSplitStrategy = promptSelectSingleItem("Split By:", splitStrategyOptions, 5);
        if (optnSelectedSplitStrategy.isEmpty()) {
            writer.println("Split cancelled");
            getTerminal().flush();
            return;
        }

        SplitStrategy selectedSplitStrategy = optnSelectedSplitStrategy.get();

        // if strategy <> EQUAL, input amount/share/perct for each friend
        if (!selectedSplitStrategy.equals(SplitStrategy.EQUAL)) {
            double remaining = selectedSplitStrategy == SplitStrategy.PERCENT
                    ? 100.0
                    : txn.getAmount();

            // Prompt input for each friend
            for (Friend friend : selectedFriends) {
                String unit = switch (selectedSplitStrategy) {
                    case PERCENT -> " (%)";
                    case SHARE -> " (shares)";
                    case CUSTOM -> " (₹)";
                    default -> "";
                };

                String defaultValue;
                if (selectedSplitStrategy == SplitStrategy.SHARE) {
                    defaultValue = "1";
                } else {
                    double rem = Math.max(0.0, remaining);
                    defaultValue = (rem % 1 == 0)
                            ? String.format(Locale.ROOT, "%.0f", rem)
                            : String.format(Locale.ROOT, "%.2f", rem);
                }

                Optional<String> optnValue = promptString(friend.name() + unit + ":", defaultValue);
                if (optnValue.isPresent()) {
                     try {
                         double value = Double.parseDouble(optnValue.get().trim());
                         valuePerFriend.put(friend, value);
                         remaining -= value;
                     } catch (NumberFormatException e) {
                         writer.println("⚠ Invalid number: " + optnValue.get());
                         getTerminal().flush();
                         return;
                     }
                 }
            }
        }

        // Save split
        SplitInput splitInput = SplitInput.builder()
                .amount(txn.getAmount())
                .strategy(selectedSplitStrategy)
                .valuePerFriend(valuePerFriend)
                .build();

        try {
            SplitResult splitResult = splitService.split(txn.getId(), splitInput);
            writer.println(String.format("%n✓ Split saved successfully!"));
            writer.println(String.format("  • Your share: ₹%.2f", splitResult.myShare()));
            for (TransactionSplit split : splitResult.splits()) {
                writer.println(String.format("  • %s owes: ₹%.2f", split.friendName(), split.amount()));
            }
        } catch (InvalidSplitException e) {
            writer.println("⚠ Split failed: " + e.getMessage());
        } catch (Exception e) {
            writer.println("⚠ Unexpected error while splitting: " + e.getMessage());
            log.error("Failed to split transaction {}", txn.getId(), e);
        } finally {
            getTerminal().flush();
        }
    }

    private <T> List<T> promptSelectMultiItems(String title, List<SelectorItem<T>> items) {
        MultiItemSelector<T, SelectorItem<T>> component = new MultiItemSelector<>(
                getTerminal(),
                items,
                title,
                null
        );
        component.setResourceLoader(getResourceLoader());
        component.setTemplateExecutor(getTemplateExecutor());

        MultiItemSelector.MultiItemSelectorContext<T, SelectorItem<T>> context =
                component.run(MultiItemSelector.MultiItemSelectorContext.empty());

        return context.getResultItems() != null
                ? context.getResultItems().stream().map(SelectorItem::getItem).toList()
                : List.of();
    }

        /**
         * Helper method reusing AbstractShellComponent getters
         */
    private <T> Optional<T> promptSelectSingleItem(String title, List<SelectorItem<T>> items, int maxItems) {
        SingleItemSelector<T, SelectorItem<T>> component = new SingleItemSelector<>(
                getTerminal(),
                items,
                title,
                null
        );

        component.setResourceLoader(getResourceLoader());
        component.setTemplateExecutor(getTemplateExecutor());
        if (maxItems > 0) {
            component.setMaxItems(maxItems);
        }

        SingleItemSelector.SingleItemSelectorContext<T, SelectorItem<T>> context =
                component.run(SingleItemSelector.SingleItemSelectorContext.empty());

        return context.getResultItem().map(SelectorItem::getItem);
    }

    private Optional<String> promptString(String title, String defaultValue) {
        Terminal terminal = safeGetTerminal();
        if (terminal == null) {
            return Optional.ofNullable(defaultValue);
        }
        StringInput component = new StringInput(terminal, title, defaultValue);
        component.setResourceLoader(getResourceLoader());
        component.setTemplateExecutor(getTemplateExecutor());

        StringInput.StringInputContext context = component.run(StringInput.StringInputContext.empty());
        String result = context.getResultValue();
        return Optional.ofNullable(result).filter(s -> !s.isBlank());
    }

    private Terminal safeGetTerminal() {
        try {
            return getTerminal();
        } catch (Exception e) {
            return null;
        }
    }

    private boolean promptRule(
            NormalizedTransaction txn,
            List<SelectorItem<String>> txnTypeOptions,
            List<SelectorItem<String>> txnCategoryOptions) {

        PrintWriter writer = getTerminal().writer();

        boolean hasId = txn.getCounterpartyId() != null && !txn.getCounterpartyId().isBlank();
        boolean hasName = txn.getCounterparty() != null && !txn.getCounterparty().isBlank();

        if (!hasId && !hasName) {
            writer.println("⚠ Cannot create rule: transaction has neither counterparty ID nor counterparty name");
            getTerminal().flush();
            return false;
        }

        // Check if rule already exists
        boolean isOverwrite = false;
        Optional<ReviewService.ExistingRuleMatch> existingRule =
                reviewService.findExistingRule(txn.getCounterpartyId(), txn.getCounterparty());
        if (existingRule.isPresent()) {
            ReviewService.ExistingRuleMatch match = existingRule.get();
            MappingRule rule = match.rule();

            String categoryDisplay = rule.txnCategory() != null ? " / " + rule.txnCategory().name() : "";
            String typeDisplay = rule.txnType() != null ? rule.txnType().name() : "-";

            writer.println(String.format("%nℹ Existing rule: %s (%s) -> %s%s",
                    match.matchKey(), match.matchType().name(), typeDisplay, categoryDisplay));
            getTerminal().flush();

            List<SelectorItem<String>> overwriteOptions = List.of(
                    SelectorItem.of("Keep existing rule", "KEEP"),
                    SelectorItem.of("Overwrite rule", "OVERWRITE")
            );
            Optional<String> choice = promptSelectSingleItem("Do you want to overwrite this rule?", overwriteOptions, 2);
            if (choice.isEmpty() || "KEEP".equals(choice.get())) {
                writer.println("Keeping existing rule");
                getTerminal().flush();
                return false;
            }
            isOverwrite = true;
        }

        SaveRule.SaveRuleByType ruleType;
        String ruleIdentifier;

        if (hasId && hasName) {
            // has both Id and name, prompt user to choose one
            List<SelectorItem<SaveRule.SaveRuleByType>> idOptions = List.of(
                    SelectorItem.of("Counterparty ID (" + txn.getCounterpartyId() + ")", SaveRule.SaveRuleByType.COUNTERPARTY_ID),
                    SelectorItem.of("Counterparty Name (" + txn.getCounterparty() + ")", SaveRule.SaveRuleByType.COUNTERPARTY_NAME)
            );
            Optional<SaveRule.SaveRuleByType> selected = promptSelectSingleItem("Save rule by:", idOptions, 5);
            if (selected.isEmpty()) {
                writer.println("Rule creation cancelled");
                getTerminal().flush();
                return false;
            }
            ruleType = selected.get();
            ruleIdentifier = (ruleType == SaveRule.SaveRuleByType.COUNTERPARTY_ID)
                    ? txn.getCounterpartyId()
                    : txn.getCounterparty();
        } else if (hasId) {
            ruleType = SaveRule.SaveRuleByType.COUNTERPARTY_ID;
            ruleIdentifier = txn.getCounterpartyId();
            writer.println("Saving rule by Counterparty ID: " + ruleIdentifier);
            getTerminal().flush();
        } else {
            ruleType = SaveRule.SaveRuleByType.COUNTERPARTY_NAME;
            ruleIdentifier = txn.getCounterparty();
            writer.println("Saving rule by Counterparty Name: " + ruleIdentifier);
            getTerminal().flush();
        }

        // Ensure Type is present
        TxnType txnType = txn.getType();
        if (isOverwrite || txnType == null) {
            Optional<String> selectedType = promptSelectSingleItem("Select type:", txnTypeOptions, 5);
            if (selectedType.isEmpty()) {
                writer.println("Rule creation cancelled");
                getTerminal().flush();
                return false;
            }
            txnType = TxnType.valueOf(selectedType.get());
        }

        // Ensure Category is present if required by Type
        TxnCategory txnCategory = txn.getCategory();
        if (isOverwrite || (requiresCategory(txnType) && txnCategory == null)) {
            if (requiresCategory(txnType)) {
                Optional<String> selectedCategory = promptSelectSingleItem("Select category:", txnCategoryOptions, 5);
                if (selectedCategory.isEmpty()) {
                    writer.println("Rule creation cancelled");
                    getTerminal().flush();
                    return false;
                }
                txnCategory = TxnCategory.valueOf(selectedCategory.get());
            } else {
                txnCategory = null;
            }
        }

        SaveRule saveRule = SaveRule.builder()
                .saveRuleByType(ruleType)
                .id(ruleIdentifier)
                .autoReview(true)
                .build();

        try {
            int otherAutoResolved = reviewService.saveRuleAndAutoResolve(txn.getId(), saveRule, txnType, txnCategory, isOverwrite);
            String categoryDisplay = txnCategory != null ? " / " + txnCategory.name() : "";
            String actionMessage = isOverwrite ? "✓ Rule updated" : "✓ Rule saved";
            writer.println(String.format("%n%s: %s (%s) -> %s%s",
                    actionMessage, ruleIdentifier, ruleType.name(), txnType.name(), categoryDisplay));
            writer.println("✓ Current transaction resolved");
            if (otherAutoResolved > 0) {
                writer.println(String.format("✓ Auto-resolved %d other pending transaction(s) matching this rule for this statement", otherAutoResolved));
            }
            return true;
        } catch (DuplicateMappingRuleException e) {
            writer.println("⚠ " + e.getMessage());
            log.warn("Rule already exists for txn {}", txn.getId(), e);
        } catch (Exception e) {
            writer.println("⚠ Failed to save rule: " + e.getMessage());
            log.error("Failed to save rule for txn {}", txn.getId(), e);
        } finally {
            getTerminal().flush();
        }
        return false;
    }

    private void printAutoReviewedSkip(PrintWriter writer, String icon, int index, int total, NormalizedTransaction txn) {
        String categoryStr = txn.getCategory() != null ? " / " + txn.getCategory() : "";
        String typeStr = txn.getType() != null ? txn.getType().name() : "RESOLVED";
        String cpName = (txn.getCounterparty() != null && !txn.getCounterparty().isBlank())
                ? txn.getCounterparty()
                : (txn.getCounterpartyId() != null ? txn.getCounterpartyId() : "-");
        writer.println(String.format("%s Skipping [%d/%d] %s (%s): auto-reviewed per rule as %s%s",
                icon, index + 1, total, cpName, readFriendlyDateTime(txn.getDatetime()), typeStr, categoryStr));
        writer.flush();
    }

    private enum ReviewNavAction {
        CATEGORIZE,
        NEXT,
        PREV,
        QUIT,
        SPLIT,
        RULE
    }

    /**
     * Map allowed actions to keystrokes
     */
    private KeyMap<ReviewNavAction> buildReviewKeyMap() {
        KeyMap<ReviewNavAction> keyMap = new KeyMap<>();

        // Next/Skip: Right arrow, 'n', 'N'
        keyMap.bind(ReviewNavAction.NEXT, "\033[C", "\033OC", "n", "N");
        String keyRight = KeyMap.key(getTerminal(), InfoCmp.Capability.key_right);
        if (keyRight != null) {
            keyMap.bind(ReviewNavAction.NEXT, keyRight);
        }

        // Prev/Back: Left arrow, 'p', 'P'
        keyMap.bind(ReviewNavAction.PREV, "\033[D", "\033OD", "p", "P");
        String keyLeft = KeyMap.key(getTerminal(), InfoCmp.Capability.key_left);        // fallback
        if (keyLeft != null) {
            keyMap.bind(ReviewNavAction.PREV, keyLeft);
        }

        // Categorize: Enter, 'c', 'C'
        keyMap.bind(ReviewNavAction.CATEGORIZE, "\r", "\n", "c", "C");

        // Quit: 'q', 'Q', Esc
        keyMap.bind(ReviewNavAction.QUIT, "q", "Q", "\033");

        // Split: 's', 'S'
        keyMap.bind(ReviewNavAction.SPLIT, "s", "S");

        // Rule: 'r', 'R'
        keyMap.bind(ReviewNavAction.RULE, "r", "R");

        return keyMap;
    }

    /**
     * Read a single navigation keystroke instantly (without waiting for the user to press Enter)
     * and safely restore the terminal afterward
     */
    private ReviewNavAction readNavAction(BindingReader bindingReader, KeyMap<ReviewNavAction> keyMap) {
        Attributes prev = getTerminal().enterRawMode();
        try {
            ReviewNavAction action = null;
            // Loop is required since user can press any random characters on the keyboard but we want to only
            // capture what's in our keymap
            while (action == null) {
                action = bindingReader.readBinding(keyMap);
            }
            return action;
        } finally {
            getTerminal().setAttributes(prev);
        }
    }

    // Determines PDF using magic bytes in file header
    private boolean isPdf(File file) {
        byte[] header = new byte[5];
        try (InputStream is = new FileInputStream(file)) {
            int read = is.read(header);
            if (read < 5) return false;
            // Check for ASCII "%PDF-"
            return header[0] == '%' && header[1] == 'P' && header[2] == 'D' && header[3] == 'F' && header[4] == '-';
        } catch (IOException e) {
            return false;
        }
    }

    private String renderTable(List<NormalizedTransaction> transactions, String filename, StatementType type, int totalInFile, int duplicatesSkipped) {
        DateTimeFormatter dtf = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

        // Prepare 2D data grid: (N + 1) rows, 7 columns
        String[][] data = new String[transactions.size() + 1][7];
        data[0] = new String[]{
                "Date/Time", "Amount (₹)", "Flow", "Type", "Mode", "Counterparty ID",
                "Counterparty", "Counterparty Type", "Comment", "Category", "Status"};

        for (int i = 0; i < transactions.size(); i++) {
            NormalizedTransaction txn = transactions.get(i);
            data[i + 1] = new String[]{
                    txn.getDatetime() != null ? txn.getDatetime().format(dtf) : "-",
                    txn.getAmount() != null ? String.format("%.2f", txn.getAmount()) : "0.00",
                    txn.getDirection() != null ? txn.getDirection().name() : "-",
                    txn.getType() != null ? txn.getType().name() : "-",
                    txn.getMode() != null ? txn.getMode().name() : "-",
                    txn.getCounterpartyId() != null ? txn.getCounterpartyId() : "-",
                    txn.getCounterparty() != null ? txn.getCounterparty() : "-",
                    txn.getCounterpartyType() != null ? txn.getCounterpartyType().name() : "-",
                    txn.getUserComment() != null ? txn.getUserComment() : "-",
                    txn.getCategory() != null ? txn.getCategory().name() : "UNASSIGNED",
                    txn.getReviewStatus() != null ? txn.getReviewStatus().name() : "-"
            };
        }

        TableModel model = new ArrayTableModel(data);
        TableBuilder tableBuilder = new TableBuilder(model);

        // Add styling (fancy_light uses clean Unicode box characters: ┌─┬─┐)
        tableBuilder.addFullBorder(BorderStyle.fancy_light);

        // Render with max terminal width (e.g., 120 columns)
        String renderedTable = tableBuilder.build().render(140);

        Long statementId = !transactions.isEmpty() ? transactions.get(0).getStatementId() : null;

//        return String.format("%nParsed %d transactions from %s (%s):%n%n%s%n%s%n",
//                transactions.size(), filename, type, statementId, renderedTable);

        int newTotal = transactions.size();
        int pendingReview = reviewService.findPendingReviewTransaction(statementId).size();

        if (duplicatesSkipped > 0) {
            return String.format("%nStatementId: %s%nImported %d new transaction(s) (out of %d in file) from %s (%s).%n[%d/%d] need review%n",
                    statementId, newTotal, totalInFile, filename, type, pendingReview, newTotal);
        } else {
            return String.format("%nStatementId: %s%nParsed %d transactions from %s (%s).%n[%d/%d] need review%n",
                    statementId, newTotal, filename, type, pendingReview, newTotal);
        }
    }

    private String renderStatementsTable(List<StatementService.StatementSummary> summaries) {
        DateTimeFormatter dtf = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

        String[][] data = new String[summaries.size() + 1][6];
        data[0] = new String[]{"Statement ID", "Instrument", "Uploaded At", "File", "Status", "Review Progress"};

        for (int i = 0; i < summaries.size(); i++) {
            StatementService.StatementSummary summary = summaries.get(i);
            Statement stmt = summary.statement();

            String createdAtStr = stmt.createdAt() != null ? stmt.createdAt().format(dtf) : "-";
            String filename = stmt.filePath() != null ? new File(stmt.filePath()).getName() : "-";
            String status = stmt.reviewStatus() != null ? stmt.reviewStatus().name() : "-";
            String progress = summary.pendingTransactions() == 0
                    ? "✓ Completed (" + summary.totalTransactions() + ")"
                    : summary.pendingTransactions() + " / " + summary.totalTransactions() + " pending";

            data[i + 1] = new String[]{
                    stmt.id() != null ? stmt.id().toString() : "-",
                    stmt.instrumentId() != null ? stmt.instrumentId() : "-",
                    createdAtStr,
                    filename,
                    status,
                    progress
            };
        }

        TableModel model = new ArrayTableModel(data);
        TableBuilder tableBuilder = new TableBuilder(model);
        tableBuilder.addFullBorder(BorderStyle.fancy_light);

        return String.format("%nStatements (%d shown):%n%s%n",
                summaries.size(), tableBuilder.build().render(140));
    }

    private String renderDuplicatesTable(List<StatementOverlapSummary> summaries) {
        DateTimeFormatter dtf = DateTimeFormatter.ofPattern("yyyy-MM-dd");

        String[][] data = new String[summaries.size() + 1][4];
        data[0] = new String[]{"Existing Statement ID", "Instrument", "Duplicates", "Overlapping Period"};

        for (int i = 0; i < summaries.size(); i++) {
            StatementOverlapSummary summary = summaries.get(i);
            String period = (summary.minDate() != null && summary.maxDate() != null)
                    ? summary.minDate().format(dtf) + " to " + summary.maxDate().format(dtf)
                    : "-";

            data[i + 1] = new String[]{
                    summary.statementId() != null ? summary.statementId().toString() : "-",
                    summary.instrumentId() != null ? summary.instrumentId() : "-",
                    String.valueOf(summary.duplicateCount()),
                    period
            };
        }

        TableModel model = new ArrayTableModel(data);
        TableBuilder tableBuilder = new TableBuilder(model);
        tableBuilder.addFullBorder(BorderStyle.fancy_light);
        return tableBuilder.build().render(120);
    }

    private void handleEnrichmentStatusCheck(Long statementId, PrintWriter writer) {
        if (!enrichmentService.isEnabled()) {
            return;
        }

        EnrichmentStatus status = enrichmentService.getStatus(statementId);

        if (status == EnrichmentStatus.IN_PROGRESS) {
            List<SelectorItem<String>> options = List.of(
                    SelectorItem.of("Wait for enrichment to complete", "WAIT"),
                    SelectorItem.of("Continue review without waiting", "CONTINUE")
            );

            Optional<String> choice = promptSelectSingleItem(
                    "⏳ Email enrichment is currently running in the background:", options, 2
            );

            if (choice.isPresent() && "WAIT".equals(choice.get())) {
                writer.println("Waiting for email enrichment to complete...");
                writer.flush();
                int attempts = 0;
                while (enrichmentService.getStatus(statementId) == EnrichmentStatus.IN_PROGRESS && attempts < 30) {
                    try {
                        Thread.sleep(1000);
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                    attempts++;
                }
                EnrichmentStatus finalStatus = enrichmentService.getStatus(statementId);
                if (finalStatus == EnrichmentStatus.COMPLETED) {
                    writer.println("✓ Email enrichment completed successfully!");
                } else if (finalStatus == EnrichmentStatus.FAILED) {
                    writer.println("⚠️ Email enrichment failed: " + enrichmentService.getErrorMessage(statementId));
                }
                writer.flush();
            }
        } else if (status == EnrichmentStatus.FAILED) {
            String errorMsg = enrichmentService.getErrorMessage(statementId);
            String title = (errorMsg != null && !errorMsg.isBlank())
                    ? "⚠️ Email enrichment failed (" + errorMsg + "):"
                    : "⚠️ Email enrichment failed:";

            List<SelectorItem<String>> options = List.of(
                    SelectorItem.of("Retry enrichment in background", "RETRY"),
                    SelectorItem.of("Continue review without enrichment", "CONTINUE")
            );

            Optional<String> choice = promptSelectSingleItem(title, options, 2);

            if (choice.isPresent() && "RETRY".equals(choice.get())) {
                writer.println("Retrying email enrichment in background...");
                writer.flush();
                enrichmentService.retryEnrichment(statementId);
            }
        }
    }
}
