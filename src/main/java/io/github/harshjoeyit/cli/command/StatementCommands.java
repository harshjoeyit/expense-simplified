package io.github.harshjoeyit.cli.command;

import io.github.harshjoeyit.core.dedup.DeduplicationResult;
import io.github.harshjoeyit.core.dedup.StatementOverlapSummary;
import io.github.harshjoeyit.core.exception.DuplicateMappingRuleException;
import io.github.harshjoeyit.core.exception.InvalidMappingRule;
import io.github.harshjoeyit.core.exception.InvalidStatementId;
import io.github.harshjoeyit.core.exception.InvalidTransactionId;
import io.github.harshjoeyit.core.mapping.model.MappingRule;
import io.github.harshjoeyit.core.mapping.model.SaveRule;
import io.github.harshjoeyit.core.model.*;
import io.github.harshjoeyit.core.parse.exception.PdfPasswordException;
import io.github.harshjoeyit.core.model.TxnDirection;
import io.github.harshjoeyit.core.model.TxnType;
import io.github.harshjoeyit.enrichment.model.EnrichmentStatus;
import io.github.harshjoeyit.enrichment.model.TransactionItem;
import io.github.harshjoeyit.enrichment.parser.EmailParserUtils;
import io.github.harshjoeyit.enrichment.service.EmailAccountService;
import io.github.harshjoeyit.enrichment.service.EnrichmentService;
import io.github.harshjoeyit.export.model.CsvExportInput;
import io.github.harshjoeyit.export.model.CsvExportResult;
import io.github.harshjoeyit.export.model.ExportExclusionReason;
import io.github.harshjoeyit.cli.helper.OnboardingPromptHelper;
import io.github.harshjoeyit.cli.helper.SplitPromptHelper;
import io.github.harshjoeyit.cli.helper.TerminalPromptHelper;
import io.github.harshjoeyit.export.model.ExportPreflightResult;
import io.github.harshjoeyit.export.service.CsvExportService;
import io.github.harshjoeyit.core.model.StatementImportResult;
import io.github.harshjoeyit.service.InstrumentService;
import io.github.harshjoeyit.service.ReviewService;
import io.github.harshjoeyit.service.StatementService;
import io.github.harshjoeyit.settings.model.AppSettingKey;
import io.github.harshjoeyit.settings.service.SettingsService;
import lombok.extern.slf4j.Slf4j;
import org.jline.keymap.BindingReader;
import org.jline.keymap.KeyMap;
import org.jline.terminal.Attributes;
import org.jline.terminal.Terminal;
import org.springframework.beans.factory.annotation.Autowired;
import org.jline.utils.InfoCmp;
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

import java.io.*;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Slf4j
@Command(group = "Statement Parsing Commands")
public class StatementCommands extends AbstractShellComponent {

    private static final char[] SPINNER_CHARS = new char[]{'⠋', '⠙', '⠹', '⠸', '⠼', '⠴', '⠦', '⠧', '⠇', '⠏'};
    private static final int MAX_PDF_PASSWORD_ATTEMPTS = 3;

    private final StatementService statementService;
    private final InstrumentService instrumentService;
    private final ReviewService reviewService;
    private final CsvExportService csvExportService;
    private final SplitPromptHelper splitPromptHelper;
    private final TerminalPromptHelper promptHelper;
    private final EnrichmentService enrichmentService;
    private final SettingsService settingsService;
    private final OnboardingPromptHelper onboardingHelper;
    private final EmailAccountService emailAccountService;

    public StatementCommands(
            StatementService statementService,
            InstrumentService instrumentService,
            ReviewService reviewService,
            CsvExportService csvExportService,
            SplitPromptHelper splitPromptHelper,
            TerminalPromptHelper promptHelper,
            EnrichmentService enrichmentService,
            SettingsService settingsService) {
        this(statementService, instrumentService, reviewService, csvExportService,
                splitPromptHelper, promptHelper, enrichmentService, settingsService, null, null);
    }

    @Autowired
    public StatementCommands(
            StatementService statementService,
            InstrumentService instrumentService,
            ReviewService reviewService,
            CsvExportService csvExportService,
            SplitPromptHelper splitPromptHelper,
            TerminalPromptHelper promptHelper,
            EnrichmentService enrichmentService,
            SettingsService settingsService,
            OnboardingPromptHelper onboardingHelper,
            EmailAccountService emailAccountService) {
        this.statementService = statementService;
        this.instrumentService = instrumentService;
        this.reviewService = reviewService;
        this.csvExportService = csvExportService;
        this.splitPromptHelper = splitPromptHelper;
        this.promptHelper = promptHelper;
        this.enrichmentService = enrichmentService;
        this.settingsService = settingsService;
        this.onboardingHelper = onboardingHelper;
        this.emailAccountService = emailAccountService;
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
            return "No statements found. Use 'import' command to import a statement.";
        }

        return renderStatementsTable(summaries);
    }

    @Command(
            command = "import",
            alias = "parse",
            description = "Import statement"
    )
    public String importStatement(
            @Option(longNames = "file", shortNames = 'f', required = true, description = "Absolute path to statement file: /Users/tminus1/Downloads/statement.csv") File file,
            @Option(longNames = "instrument", shortNames = 'i', description = "Instrument: Banks account, credit card identifier") String instrumentId
    ) {
        // Validate if file exists
        if (!file.exists() || !file.isFile()) {
            return "Error: File not found: " + file.getAbsolutePath();
        }

        String resolvedInstrumentId = resolveInstrumentId(instrumentId);
        if (resolvedInstrumentId == null || resolvedInstrumentId.isBlank()) {
            if (instrumentService.getAllInstruments().isEmpty()) {
                return "Error: No instruments configured yet. Run 'setup' or 'instrument-add' to add your bank account or credit card first.";
            }
            return "Error: Instrument is required.";
        }

        // Determine file type
        FileType fileType = isPdf(file) ? FileType.PDF : FileType.DELIMITED;

        // Determine file statementType
        Optional<StatementType> statementType = instrumentService.getStatementType(resolvedInstrumentId);
        if (statementType.isEmpty()) {
            if (instrumentService.getAllInstruments().isEmpty()) {
                return "Error: No instruments configured yet. Run 'setup' or 'instrument-add' to add your bank account or credit card first.";
            }
            return String.format(
                    "Error: Unknown instrument '%s'. Run 'instruments' to view configured IDs or 'instrument-add' to add one.",
                    resolvedInstrumentId);
        }
        log.info("Using statement type: {}, fileType: {}", statementType, fileType);

        try {
            StatementImportResult statementImportResult = importWithPasswordPrompt(
                    file, fileType, statementType.get(), resolvedInstrumentId);
            if (statementImportResult == null) {
                return "Import cancelled. Password is required to unlock " + file.getName();
            }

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

            if (emailAccountService != null && emailAccountService.getAllAccounts().isEmpty()) {
                sb.append("\n💡 Tip: Run 'email-account-add' to auto-fetch Swiggy/Amazon/Flipkart item details.\n");
            }

            return sb.toString();
        } catch (PdfPasswordException e) {
            log.warn("PDF password attempts exhausted for {}: {}", file.getName(), e.getMessage());
            return "Import failed: " + e.getMessage();
        } catch (Exception e) {
            log.error("Error importing statement", e);
            return "Error importing statement: " + e.getMessage();
        }
    }

    public String parse(File file, String instrumentId) {
        return importStatement(file, instrumentId);
    }

    private String resolveInstrumentId(String instrumentId) {
        if (instrumentId != null && !instrumentId.isBlank()) {
            return instrumentId.trim();
        }
        if (onboardingHelper == null) {
            return null;
        }
        Terminal terminal = safeGetTerminal();
        ResourceLoader resourceLoader = safeGetResourceLoader();
        TemplateExecutor templateExecutor = safeGetTemplateExecutor();
        if (instrumentService.getAllInstruments().isEmpty()) {
            if (onboardingHelper.promptYesNo(
                    "No instruments configured yet. Add one now?", true, terminal, resourceLoader, templateExecutor)) {
                return onboardingHelper.promptAndAddInstrument(terminal, resourceLoader, templateExecutor)
                        .map(Instrument::id)
                        .orElse(null);
            }
            return null;
        }
        return onboardingHelper.promptSelectInstrument(
                "Select instrument:", terminal, resourceLoader, templateExecutor).orElse(null);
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

                // Consider pre-categorized if type if present, with category (if required by the type)
                boolean isPreCategorized = txn.getType() != null
                        && (!txn.getType().requiresCategory() || txn.getCategory() != null);

                // Show transaction snapshot
                if (isPreCategorized) {
                    String categoryPart = txn.getCategory() != null ? " | " + txn.getCategory() : "";
                    String remarksPart = (txn.getReviewRemarks() != null && !txn.getReviewRemarks().isBlank())
                            ? " | " + EmailParserUtils.truncate(txn.getReviewRemarks(), 15)
                            : "";
                    writer.println(String.format("%n[%d/%d] ✅ %s | %s | ₹%.2f (%s%s) | %s | %s | %s%s%s",
                            i + 1, transactions.size(), readFriendlyDateTime(txn.getDatetime()), txn.getMode(),
                            txn.getAmount(), dir, shareInfo, counterparty, comment, txn.getType(), categoryPart, remarksPart));
                } else {
                    writer.println(String.format("%n[%d/%d] %s | %s | ₹%.2f (%s%s) | %s | %s",
                            i + 1, transactions.size(), readFriendlyDateTime(txn.getDatetime()), txn.getMode(),
                            txn.getAmount(), dir, shareInfo, counterparty, comment));
                }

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
                if (isPreCategorized) {
                    writer.println("[Enter] Confirm  [c] Change Category  [s] Split  [r] Save Rule  [n/→] Next  [p/←] Prev  [q] Quit");
                } else {
                    writer.println("[c/Enter] Categorize  [s] Split  [r] Save Rule  [n/→] Next  [p/←] Prev  [q] Quit");
                }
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

                if (action == ReviewNavAction.CONFIRM && isPreCategorized) {
                    resolveWithFeedback(
                            txn,
                            txn.getType(),
                            txn.getCategory(),
                            txn.getReviewRemarks(),
                            "✓ Resolved",
                            writer
                    );
                    i++;
                    continue;
                }

                if (action == ReviewNavAction.CATEGORIZE || (action == ReviewNavAction.CONFIRM && !isPreCategorized)) {
                    boolean resolved = handleCategorize(txn, txnTypeOptions, txnCategoryOptions, writer);
                    if (resolved) {
                        i++;
                    }
                    continue;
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

        String effectiveOutputDir = outputDir;
        if (effectiveOutputDir == null || effectiveOutputDir.isBlank()) {
            Optional<String> defaultDir = settingsService.getSetting("default_export_dir");
            if (defaultDir.isPresent() && !defaultDir.get().isBlank()) {
                effectiveOutputDir = defaultDir.get().trim();
            } else {
                Optional<String> prompted = promptString("Enter default export directory:", "./export");
                String chosenDir = prompted.filter(s -> !s.isBlank()).orElse("./export").trim();
                settingsService.setSetting(AppSettingKey.DEFAULT_EXPORT_DIR, chosenDir);
                Terminal terminal = safeGetTerminal();
                if (terminal != null) {
                    PrintWriter writer = terminal.writer();
                    writer.println("✓ Default export directory saved to settings.");
                    terminal.flush();
                }
                effectiveOutputDir = chosenDir;
            }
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
            CsvExportResult exportResult = csvExportService.export(input, profile, effectiveOutputDir);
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
        return txnType != null && txnType.requiresCategory();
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
        splitPromptHelper.promptSplit(txn, getTerminal(), getResourceLoader(), getTemplateExecutor());
    }

        /**
         * Helper method reusing AbstractShellComponent getters
         */
    private <T> Optional<T> promptSelectSingleItem(String title, List<SelectorItem<T>> items, int maxItems) {
        return promptHelper.promptSelectSingleItem(title, items, maxItems, safeGetTerminal(), safeGetResourceLoader(), safeGetTemplateExecutor());
    }

    private Optional<String> promptString(String title, String defaultValue) {
        return promptHelper.promptString(title, defaultValue, safeGetTerminal(), safeGetResourceLoader(), safeGetTemplateExecutor());
    }

    private Optional<String> promptPassword(String title) {
        return promptHelper.promptPassword(title, safeGetTerminal(), safeGetResourceLoader(), safeGetTemplateExecutor());
    }

    private StatementImportResult importWithPasswordPrompt(
            File file,
            FileType fileType,
            StatementType statementType,
            String instrumentId) throws IOException {
        if (fileType != FileType.PDF) {
            return statementService.importStatement(file, fileType, statementType, instrumentId);
        }

        try {
            return statementService.importStatement(file, FileType.PDF, statementType, instrumentId, null);
        } catch (PdfPasswordException initialException) {
            List<String> autoCandidates = statementService.resolvePdfPasswordCandidates(statementType, instrumentId);
            for (String candidate : autoCandidates) {
                try {
                    return statementService.importStatement(file, FileType.PDF, statementType, instrumentId, candidate);
                } catch (PdfPasswordException ignored) {
                }
            }

            String password = null;
            int attempts = 0;
            boolean incorrect = initialException.isIncorrectPassword();
            while (true) {
                if (attempts >= MAX_PDF_PASSWORD_ATTEMPTS) {
                    throw new PdfPasswordException(
                            "Incorrect PDF password after " + MAX_PDF_PASSWORD_ATTEMPTS + " attempts for " + file.getName(),
                            true,
                            initialException
                    );
                }
                String promptTitle = incorrect
                        ? "Incorrect password. Enter PDF password (leave blank to cancel):"
                        : "PDF is password-protected. Enter PDF password (leave blank to cancel):";
                Optional<String> entered = promptPassword(promptTitle);
                if (entered.isEmpty()) {
                    return null;
                }
                password = entered.get();
                attempts++;
                try {
                    return statementService.importStatement(file, FileType.PDF, statementType, instrumentId, password);
                } catch (PdfPasswordException e) {
                    incorrect = e.isIncorrectPassword();
                }
            }
        }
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

        Optional<String> autoResolveChoice = promptString(
                "? Auto-resolve matching transactions silently in future? (Y/n)", "Y");
        boolean autoReview = autoResolveChoice
                .map(s -> {
                    String trimmed = s.trim();
                    return !trimmed.equalsIgnoreCase("n") && !trimmed.equalsIgnoreCase("no");
                })
                .orElse(true);

        SaveRule saveRule = SaveRule.builder()
                .saveRuleByType(ruleType)
                .id(ruleIdentifier)
                .autoReview(autoReview)
                .build();

        try {
            int otherAutoResolved = reviewService.saveRuleAndAutoResolve(txn.getId(), saveRule, txnType, txnCategory, isOverwrite);
            String categoryDisplay = txnCategory != null ? " / " + txnCategory.name() : "";
            String actionMessage = isOverwrite ? "✓ Rule updated" : "✓ Rule saved";
            String autoResolveTag = autoReview ? "[auto-resolve: on]" : "[auto-resolve: off]";
            writer.println(String.format("%n%s: %s (%s) -> %s%s %s",
                    actionMessage, ruleIdentifier, ruleType.name(), txnType.name(), categoryDisplay, autoResolveTag));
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

    private boolean handleCategorize(
            NormalizedTransaction txn,
            List<SelectorItem<String>> txnTypeOptions,
            List<SelectorItem<String>> txnCategoryOptions,
            PrintWriter writer) {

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
                return false;
            }
        }

        TxnType txnType = null;
        TxnCategory txnCategory = null;

        // Txn type
        Optional<String> selectedTxnType = promptSelectSingleItem("Select type:", txnTypeOptions, 5);
        if (selectedTxnType.isPresent()) {
            txnType = TxnType.valueOf(selectedTxnType.get());

            // Category
            if (requiresCategory(txnType)) {
                Optional<String> selectedTxnCategory = promptSelectSingleItem("Select category:", txnCategoryOptions, 5);
                if (selectedTxnCategory.isPresent()) {
                    txnCategory = TxnCategory.valueOf(selectedTxnCategory.get());
                }
            }
        }

        // Review remarks
        String reviewRemarks = promptString("Review remarks (optional):", null).orElse(null);
        resolveWithFeedback(txn, txnType, txnCategory, reviewRemarks, "✓ Resolved", writer);
        return true;
    }

    private void resolveWithFeedback(
            NormalizedTransaction txn,
            TxnType txnType,
            TxnCategory txnCategory,
            String reviewRemarks,
            String successMessage,
            PrintWriter writer) {

        try {
            reviewService.resolveTransaction(txn.getId(), txnType, txnCategory, reviewRemarks, null);
            writer.println(successMessage);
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
        }
    }

    private enum ReviewNavAction {
        CONFIRM,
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

        // Confirm (or Categorize when uncategorized): Enter
        keyMap.bind(ReviewNavAction.CONFIRM, "\r", "\n");

        // Categorize: 'c', 'C'
        keyMap.bind(ReviewNavAction.CATEGORIZE, "c", "C");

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

        String[][] data = new String[summaries.size() + 1][7];
        data[0] = new String[]{"Statement ID", "Instrument", "Uploaded At", "File", "Status", "Enrichment", "Review Progress"};

        for (int i = 0; i < summaries.size(); i++) {
            StatementService.StatementSummary summary = summaries.get(i);
            Statement stmt = summary.statement();

            String createdAtStr = stmt.createdAt() != null ? stmt.createdAt().format(dtf) : "-";
            String filename = stmt.filePath() != null ? new File(stmt.filePath()).getName() : "-";
            String status = stmt.reviewStatus() != null ? stmt.reviewStatus().name() : "-";
            String enrichment = stmt.enrichmentStatus() != null ? stmt.enrichmentStatus().name() : "-";
            String progress = summary.pendingTransactions() == 0
                    ? "✓ Completed (" + summary.totalTransactions() + ")"
                    : summary.pendingTransactions() + " / " + summary.totalTransactions() + " pending";

            data[i + 1] = new String[]{
                    stmt.id() != null ? stmt.id().toString() : "-",
                    stmt.instrumentId() != null ? stmt.instrumentId() : "-",
                    createdAtStr,
                    filename,
                    status,
                    enrichment,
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
                waitForEnrichmentWithExtension(statementId, writer);
            }
        } else if (status == EnrichmentStatus.FAILED && !enrichmentService.isFailureDismissed(statementId)) {
            String errorMsg = enrichmentService.getErrorMessage(statementId);
            String title = (errorMsg != null && !errorMsg.isBlank())
                    ? "⚠️ Email enrichment failed (" + errorMsg + "):"
                    : "⚠️ Email enrichment failed:";

            List<SelectorItem<String>> options = List.of(
                    SelectorItem.of("Continue review without enrichment", "CONTINUE"),
                    SelectorItem.of("Retry enrichment", "RETRY")
            );

            Optional<String> choice = promptSelectSingleItem(title, options, 2);

            if (choice.isPresent() && "RETRY".equals(choice.get())) {
                writer.println("Retrying email enrichment...");
                writer.flush();
                enrichmentService.retryEnrichment(statementId);
                waitForEnrichmentWithExtension(statementId, writer);
            } else {
                enrichmentService.dismissFailure(statementId);
            }
        }
    }

    private void waitForEnrichmentWithExtension(Long statementId, PrintWriter writer) {
        int initialTimeout = getSettingInt(AppSettingKey.ENRICHMENT_WAIT_TIMEOUT_SECONDS, 60);
        int extensionTimeout = getSettingInt(AppSettingKey.ENRICHMENT_WAIT_EXTENSION_SECONDS, 30);

        boolean completed = waitForEnrichmentWithProgress(statementId, initialTimeout, "Waiting for email enrichment", writer);

        if (!completed && enrichmentService.getStatus(statementId) == EnrichmentStatus.IN_PROGRESS) {
            writer.println(String.format("%n⚠️ Email enrichment is taking longer than expected (waited %ds).", initialTimeout));
            writer.flush();

            List<SelectorItem<String>> extOptions = List.of(
                    SelectorItem.of(String.format("Yes, wait %d more seconds", extensionTimeout), "WAIT"),
                    SelectorItem.of("No, continue review without waiting", "CONTINUE")
            );

            Optional<String> extChoice = promptSelectSingleItem(
                    String.format("Would you like to wait an additional %d seconds?", extensionTimeout),
                    extOptions, 2
            );

            if (extChoice.isPresent() && "WAIT".equals(extChoice.get())) {
                completed = waitForEnrichmentWithProgress(statementId, extensionTimeout, "Waiting additional time", writer);
                if (!completed && enrichmentService.getStatus(statementId) == EnrichmentStatus.IN_PROGRESS) {
                    writer.println(String.format("%n⚠️ Email enrichment is still running in background. Continuing review without items.%n"));
                    writer.flush();
                }
            }
        }
    }

    private boolean waitForEnrichmentWithProgress(Long statementId, int maxSeconds, String label, PrintWriter writer) {
        long startTime = System.currentTimeMillis();
        int spinnerIdx = 0;

        while (enrichmentService.getStatus(statementId) == EnrichmentStatus.IN_PROGRESS) {
            long elapsedSeconds = (System.currentTimeMillis() - startTime) / 1000;
            if (elapsedSeconds >= maxSeconds) {
                break;
            }

            char spinner = SPINNER_CHARS[spinnerIdx % SPINNER_CHARS.length];
            writer.print(String.format("\r⏳ %s... (%ds / %ds) [%c]   ", label, elapsedSeconds, maxSeconds, spinner));
            writer.flush();

            try {
                Thread.sleep(250);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            spinnerIdx++;
        }

        EnrichmentStatus finalStatus = enrichmentService.getStatus(statementId);
        long totalElapsed = (System.currentTimeMillis() - startTime) / 1000;

        if (finalStatus == EnrichmentStatus.COMPLETED) {
            writer.print(String.format("\r✓ Email enrichment completed successfully in %ds!                       %n", totalElapsed));
            writer.flush();
            return true;
        } else if (finalStatus == EnrichmentStatus.FAILED) {
            writer.print(String.format("\r⚠️ Email enrichment failed: %s                                           %n",
                    enrichmentService.getErrorMessage(statementId)));
            writer.flush();
            return false;
        } else {
            // Clears spinner line if still IN_PROGRESS
            writer.print(String.format("\r                                                                       \r"));
            writer.flush();
            return false;
        }
    }

    private int getSettingInt(AppSettingKey key, int defaultVal) {
        if (settingsService == null) {
            return defaultVal;
        }
        return settingsService.getSetting(key)
                .map(s -> {
                    try {
                        return Integer.parseInt(s.trim());
                    } catch (NumberFormatException e) {
                        return defaultVal;
                    }
                })
                .orElse(defaultVal);
    }
}
