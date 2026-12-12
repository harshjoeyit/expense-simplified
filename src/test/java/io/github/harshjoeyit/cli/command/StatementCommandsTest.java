package io.github.harshjoeyit.cli.command;

import io.github.harshjoeyit.core.dedup.DeduplicationResult;
import io.github.harshjoeyit.core.dedup.DuplicateMatch;
import io.github.harshjoeyit.core.dedup.StatementOverlapSummary;
import io.github.harshjoeyit.core.model.FileType;
import io.github.harshjoeyit.core.model.NormalizedTransaction;
import io.github.harshjoeyit.core.mapping.model.SaveRule;
import io.github.harshjoeyit.core.model.Statement;
import io.github.harshjoeyit.core.model.StatementReviewStatus;
import io.github.harshjoeyit.core.model.StatementType;
import io.github.harshjoeyit.core.model.TxnCategory;
import io.github.harshjoeyit.core.model.TxnReviewStatus;
import io.github.harshjoeyit.core.parse.exception.PdfPasswordException;
import io.github.harshjoeyit.core.model.TxnDirection;
import io.github.harshjoeyit.core.model.TxnMode;
import io.github.harshjoeyit.core.model.TxnType;
import io.github.harshjoeyit.export.model.CsvExportResult;
import io.github.harshjoeyit.cli.helper.OnboardingPromptHelper;
import io.github.harshjoeyit.cli.helper.SplitPromptHelper;
import io.github.harshjoeyit.cli.helper.TerminalPromptHelper;
import io.github.harshjoeyit.core.model.Instrument;
import io.github.harshjoeyit.enrichment.service.EmailAccountService;
import io.github.harshjoeyit.enrichment.service.EnrichmentService;
import io.github.harshjoeyit.export.model.ExportExclusionReason;
import io.github.harshjoeyit.export.model.ExportPreflightResult;
import io.github.harshjoeyit.export.service.CsvExportService;
import io.github.harshjoeyit.core.model.StatementImportResult;
import io.github.harshjoeyit.service.InstrumentService;
import io.github.harshjoeyit.service.ReviewService;
import io.github.harshjoeyit.service.StatementService;
import io.github.harshjoeyit.settings.model.AppSettingKey;
import io.github.harshjoeyit.settings.service.SettingsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StatementCommandsTest {

    @Mock private StatementService statementService;
    @Mock private InstrumentService instrumentService;
    @Mock private ReviewService reviewService;
    @Mock private CsvExportService csvExportService;
    @Mock private SplitPromptHelper splitPromptHelper;
    @Mock private TerminalPromptHelper promptHelper;
    @Mock private EnrichmentService enrichmentService;
    @Mock private SettingsService settingsService;

    private StatementCommands commands;

    @BeforeEach
    void setUp() {
        commands = new StatementCommands(
                statementService,
                instrumentService,
                reviewService,
                csvExportService,
                splitPromptHelper,
                promptHelper,
                enrichmentService,
                settingsService
        );
    }

    @Test
    @DisplayName("Cross-instrument collision displays warning banner and aborts")
    void parse_whenCrossInstrumentCollision_returnsWarningBanner(@TempDir Path tempDir) throws Exception {
        File file = Files.createFile(tempDir.resolve("test.csv")).toFile();
        when(instrumentService.getStatementType("HDFC_SAVINGS")).thenReturn(Optional.of(StatementType.HDFC_ACC));

        DeduplicationResult collisionResult = new DeduplicationResult(
                List.of(),
                List.of(),
                List.of(),
                "HDFC_SALARY"
        );
        when(statementService.importStatement(eq(file), eq(FileType.DELIMITED), eq(StatementType.HDFC_ACC), eq("HDFC_SAVINGS")))
                .thenReturn(new StatementImportResult(null, collisionResult));

        String output = commands.parse(file, "HDFC_SAVINGS");

        assertThat(output)
                .contains("Cross-Instrument Collision Detected!")
                .contains("HDFC_SALARY")
                .contains("Statement was not saved. Please verify the instrument.");
    }

    @Test
    @DisplayName("import without -i when no instruments exist offers inline add and shows email tip")
    void import_withoutInstrumentWhenNoneConfigured_addsInlineAndShowsEmailTip(@TempDir Path tempDir) throws Exception {
        OnboardingPromptHelper onboardingHelper = org.mockito.Mockito.mock(OnboardingPromptHelper.class);
        EmailAccountService emailAccountService = org.mockito.Mockito.mock(EmailAccountService.class);
        StatementCommands cmd = new StatementCommands(
                statementService, instrumentService, reviewService, csvExportService,
                splitPromptHelper, promptHelper, enrichmentService, settingsService,
                onboardingHelper, emailAccountService
        );

        File file = Files.createFile(tempDir.resolve("test.csv")).toFile();
        Instrument added = Instrument.builder().id("hdfc-acc").statementType(StatementType.HDFC_ACC).description("HDFC").build();
        when(instrumentService.getAllInstruments()).thenReturn(List.of());
        when(onboardingHelper.promptYesNo(any(), eq(true), any(), any(), any())).thenReturn(true);
        when(onboardingHelper.promptAndAddInstrument(any(), any(), any())).thenReturn(Optional.of(added));
        when(instrumentService.getStatementType("hdfc-acc")).thenReturn(Optional.of(StatementType.HDFC_ACC));
        when(emailAccountService.getAllAccounts()).thenReturn(List.of());
        NormalizedTransaction txn = NormalizedTransaction.builder()
                .id(10L)
                .amount(100.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.now())
                .build();
        when(statementService.importStatement(eq(file), eq(FileType.DELIMITED), eq(StatementType.HDFC_ACC), eq("hdfc-acc")))
                .thenReturn(new StatementImportResult(
                        Statement.builder().id(1L).build(),
                        new DeduplicationResult(List.of(txn), List.of(), List.of(), null)
                ));

        String output = cmd.importStatement(file, null);

        assertThat(output).contains("Tip: Run 'email-account-add'");
    }

    @Test
    @DisplayName("import without -i when instruments exist prompts selector")
    void import_withoutInstrumentWhenConfigured_promptsSelector(@TempDir Path tempDir) throws Exception {
        OnboardingPromptHelper onboardingHelper = org.mockito.Mockito.mock(OnboardingPromptHelper.class);
        EmailAccountService emailAccountService = org.mockito.Mockito.mock(EmailAccountService.class);
        StatementCommands cmd = new StatementCommands(
                statementService, instrumentService, reviewService, csvExportService,
                splitPromptHelper, promptHelper, enrichmentService, settingsService,
                onboardingHelper, emailAccountService
        );

        File file = Files.createFile(tempDir.resolve("test.csv")).toFile();
        Instrument existing = Instrument.builder().id("hdfc-acc").statementType(StatementType.HDFC_ACC).description("HDFC").build();
        when(instrumentService.getAllInstruments()).thenReturn(List.of(existing));
        when(onboardingHelper.promptSelectInstrument(any(), any(), any(), any())).thenReturn(Optional.of("hdfc-acc"));
        when(instrumentService.getStatementType("hdfc-acc")).thenReturn(Optional.of(StatementType.HDFC_ACC));
        NormalizedTransaction txn = NormalizedTransaction.builder()
                .id(10L)
                .amount(100.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.now())
                .build();
        when(statementService.importStatement(eq(file), eq(FileType.DELIMITED), eq(StatementType.HDFC_ACC), eq("hdfc-acc")))
                .thenReturn(new StatementImportResult(
                        Statement.builder().id(1L).build(),
                        new DeduplicationResult(List.of(txn), List.of(), List.of(), null)
                ));

        cmd.importStatement(file, null);

        verify(onboardingHelper).promptSelectInstrument(any(), any(), any(), any());
    }

    @Test
    @DisplayName("import of locked HDFC_CC PDF auto-unlocks using resolved candidates without prompting")
    void import_lockedHdfcCcPdf_autoUnlocksWithoutPrompt(@TempDir Path tempDir) throws Exception {
        File file = Files.writeString(tempDir.resolve("hdfc-cc.pdf"), "%PDF-1.4\n").toFile();
        when(instrumentService.getStatementType("hdfc-cc")).thenReturn(Optional.of(StatementType.HDFC_CC));
        when(statementService.resolvePdfPasswordCandidates(StatementType.HDFC_CC, "hdfc-cc"))
                .thenReturn(List.of("HARS1508"));

        NormalizedTransaction txn = NormalizedTransaction.builder()
                .id(10L).amount(100.0).direction(TxnDirection.DEBIT).datetime(LocalDateTime.now()).build();

        when(statementService.importStatement(file, FileType.PDF, StatementType.HDFC_CC, "hdfc-cc", null))
                .thenThrow(new PdfPasswordException("Encrypted", false));
        when(statementService.importStatement(file, FileType.PDF, StatementType.HDFC_CC, "hdfc-cc", "HARS1508"))
                .thenReturn(new StatementImportResult(
                        Statement.builder().id(1L).build(),
                        new DeduplicationResult(List.of(txn), List.of(), List.of(), null)
                ));

        String output = commands.importStatement(file, "hdfc-cc");

        assertThat(output).contains("Parsed 1 transactions from hdfc-cc.pdf (HDFC_CC).");
        verify(promptHelper, org.mockito.Mockito.never()).promptPassword(any(), any(), any(), any());
    }

    @Test
    @DisplayName("100% duplicate statement displays overlap table and does not save")
    void parse_when100PercentDuplicate_returnsDuplicateWarningAndOverlapTable(@TempDir Path tempDir) throws Exception {
        File file = Files.createFile(tempDir.resolve("test.csv")).toFile();
        when(instrumentService.getStatementType("HDFC_ACC")).thenReturn(Optional.of(StatementType.HDFC_ACC));

        Long existingStmtId = 1L;
        NormalizedTransaction txn = NormalizedTransaction.builder().build();
        StatementOverlapSummary summary = new StatementOverlapSummary(
                existingStmtId,
                "HDFC_ACC",
                25,
                LocalDate.of(2024, 8, 1),
                LocalDate.of(2024, 8, 31)
        );

        DeduplicationResult fullDupResult = new DeduplicationResult(
                List.of(),
                List.of(new DuplicateMatch(txn, txn)),
                List.of(summary),
                null
        );
        when(statementService.importStatement(eq(file), eq(FileType.DELIMITED), eq(StatementType.HDFC_ACC), eq("HDFC_ACC")))
                .thenReturn(new StatementImportResult(null, fullDupResult));

        String output = commands.parse(file, "HDFC_ACC");

        assertThat(output)
                .contains("Duplicate Statement: All 1 transactions have already been imported!")
                .contains(existingStmtId.toString())
                .contains("2024-08-01 to 2024-08-31")
                .contains("Statement was not saved. No new transactions to import.");
    }

    @Test
    @DisplayName("Partial duplicates displays skipped table and table of new transactions")
    void parse_whenPartialDuplicate_returnsSkippedWarningAndTable(@TempDir Path tempDir) throws Exception {
        File file = Files.createFile(tempDir.resolve("test.csv")).toFile();
        when(instrumentService.getStatementType("HDFC_ACC")).thenReturn(Optional.of(StatementType.HDFC_ACC));

        Long existingStmtId = 1L;
        Long newStmtId = 2L;
        Statement statement = Statement.builder().id(newStmtId).build();

        NormalizedTransaction newTxn = NormalizedTransaction.builder()
                .statementId(newStmtId)
                .datetime(LocalDateTime.parse("2024-09-01T10:00:00"))
                .amount(500.0)
                .direction(TxnDirection.DEBIT)
                .type(TxnType.PURCHASE)
                .counterparty("Swiggy")
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        NormalizedTransaction dupTxn = NormalizedTransaction.builder().build();
        StatementOverlapSummary summary = new StatementOverlapSummary(
                existingStmtId,
                "HDFC_ACC",
                10,
                LocalDate.of(2024, 8, 15),
                LocalDate.of(2024, 8, 25)
        );

        DeduplicationResult partialResult = new DeduplicationResult(
                List.of(newTxn),
                List.of(new DuplicateMatch(dupTxn, dupTxn)),
                List.of(summary),
                null
        );
        when(statementService.importStatement(eq(file), eq(FileType.DELIMITED), eq(StatementType.HDFC_ACC), eq("HDFC_ACC")))
                .thenReturn(new StatementImportResult(statement, partialResult));
        when(reviewService.findPendingReviewTransaction(newStmtId)).thenReturn(List.of(newTxn));

        String output = commands.parse(file, "HDFC_ACC");

        assertThat(output)
                .contains("Transactions Summary:")
                .contains("Total in file: 2")
                .contains("Duplicates skipped: 1 (already recorded in database)")
                .contains("New transactions imported: 1")
                .contains(existingStmtId.toString())
                .contains("2024-08-15 to 2024-08-25")
                .contains("StatementId: " + newStmtId)
                .contains("Imported 1 new transaction(s) (out of 2 in file)");
    }

    @Test
    @DisplayName("0% duplicates displays standard parsed table without duplicate warning")
    void parse_whenNoDuplicates_returnsSuccessTable(@TempDir Path tempDir) throws Exception {
        File file = Files.createFile(tempDir.resolve("test.csv")).toFile();
        when(instrumentService.getStatementType("HDFC_ACC")).thenReturn(Optional.of(StatementType.HDFC_ACC));

        Long newStmtId = 2L;
        Statement statement = Statement.builder().id(newStmtId).build();

        NormalizedTransaction newTxn = NormalizedTransaction.builder()
                .statementId(newStmtId)
                .datetime(LocalDateTime.parse("2024-09-01T10:00:00"))
                .amount(500.0)
                .direction(TxnDirection.DEBIT)
                .type(TxnType.PURCHASE)
                .counterparty("Swiggy")
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        DeduplicationResult cleanResult = new DeduplicationResult(
                List.of(newTxn),
                List.of(),
                List.of(),
                null
        );
        when(statementService.importStatement(eq(file), eq(FileType.DELIMITED), eq(StatementType.HDFC_ACC), eq("HDFC_ACC")))
                .thenReturn(new StatementImportResult(statement, cleanResult));
        when(reviewService.findPendingReviewTransaction(newStmtId)).thenReturn(List.of(newTxn));

        String output = commands.parse(file, "HDFC_ACC");

        assertThat(output)
                .doesNotContain("Duplicate")
                .doesNotContain("Cross-Instrument")
                .contains("StatementId: " + newStmtId)
                .contains("Parsed 1 transactions");
    }

    @Test
    @DisplayName("export displays generated file names and absolute paths with summary counts")
    void export_whenFilesCreated_returnsFormattedFileNamesAndPaths() {
        Long stmtId = 1L;
        Path fakeExport = Path.of("./export/PURCHASE_1793543542.csv");
        when(csvExportService.exportPreflight(any())).thenReturn(new ExportPreflightResult(1, Map.of()));
        when(csvExportService.export(any(), eq("default"), eq("./export"))).thenReturn(new CsvExportResult(1, Map.of(), List.of(fakeExport)));

        String output = commands.export(stmtId, null, null, "default", "./export", false);

        assertThat(output)
                .contains("Export completed successfully:")
                .contains("PURCHASE_1793543542.csv")
                .contains(fakeExport.toAbsolutePath().normalize().toString())
                .contains("Exported: 1 transaction(s)");
    }

    @Test
    @DisplayName("export when no files created returns informative message")
    void export_whenNoFilesCreated_returnsNoTransactionsMessage() {
        Long stmtId = 1L;
        when(csvExportService.exportPreflight(any())).thenReturn(new ExportPreflightResult(0, Map.of()));
        when(csvExportService.export(any(), eq("default"), eq("./export"))).thenReturn(new CsvExportResult(0, Map.of(), List.of()));

        String output = commands.export(stmtId, null, null, "default", "./export", false);

        assertThat(output).isEqualTo("No reviewed transactions found to export.");
    }

    @Test
    @DisplayName("export with yes flag bypasses prompt and reports excluded transactions in summary")
    void export_whenPendingExcludedAndYesBypass_exportsWithoutPromptAndShowsSummary() {
        Long stmtId = 1L;
        Path fakeExport = Path.of("./export/PURCHASE_1793543542.csv");
        Map<ExportExclusionReason, Integer> excluded = Map.of(ExportExclusionReason.PENDING_REVIEW, 3);
        when(csvExportService.exportPreflight(any())).thenReturn(new ExportPreflightResult(5, excluded));
        when(csvExportService.export(any(), eq("default"), eq("./export"))).thenReturn(new CsvExportResult(5, excluded, List.of(fakeExport)));

        String output = commands.export(stmtId, null, null, "default", "./export", true);

        assertThat(output)
                .contains("Export completed successfully:")
                .contains("Exported: 5 transaction(s)")
                .contains("Excluded: 3 transaction(s)")
                .contains("Pending user review: 3");
    }

    @Test
    @DisplayName("export when pending excluded and prompt not confirmed cancels export")
    void export_whenPendingExcludedAndPromptNotConfirmed_cancelsExport() {
        Long stmtId = 1L;
        Map<ExportExclusionReason, Integer> excluded = Map.of(ExportExclusionReason.PENDING_REVIEW, 2);
        when(csvExportService.exportPreflight(any())).thenReturn(new ExportPreflightResult(4, excluded));

        // When yes is false and headless/null terminal defaults to "N", prompt returns N
        String output = commands.export(stmtId, null, null, "default", "./export", false);

        assertThat(output).isEqualTo("Export cancelled.");
    }

    @Test
    @DisplayName("export when outputDir is null uses default_export_dir from settings")
    void export_whenOutputDirNullAndDefaultSettingPresent_usesDefaultDirFromSettings() {
        Long stmtId = 1L;
        Path fakeExport = Path.of("./custom-export/PURCHASE_123.csv");
        when(settingsService.getSetting("default_export_dir")).thenReturn(Optional.of("./custom-export"));
        when(csvExportService.exportPreflight(any())).thenReturn(new ExportPreflightResult(1, Map.of()));
        when(csvExportService.export(any(), eq("default"), eq("./custom-export")))
                .thenReturn(new CsvExportResult(1, Map.of(), List.of(fakeExport)));

        String output = commands.export(stmtId, null, null, "default", null, true);

        assertThat(output).contains("Export completed successfully:");
        verify(csvExportService).export(any(), eq("default"), eq("./custom-export"));
    }

    @Test
    @DisplayName("export when outputDir is null and default setting absent prompts user and saves setting")
    void export_whenOutputDirNullAndDefaultSettingAbsent_promptsAndSavesDefaultSetting() {
        Long stmtId = 1L;
        Path fakeExport = Path.of("./export/PURCHASE_123.csv");
        when(settingsService.getSetting("default_export_dir")).thenReturn(Optional.empty());
        when(csvExportService.exportPreflight(any())).thenReturn(new ExportPreflightResult(1, Map.of()));
        when(csvExportService.export(any(), eq("default"), eq("./export")))
                .thenReturn(new CsvExportResult(1, Map.of(), List.of(fakeExport)));

        String output = commands.export(stmtId, null, null, "default", null, true);

        assertThat(output).contains("Export completed successfully:");
        verify(settingsService).setSetting(AppSettingKey.DEFAULT_EXPORT_DIR, "./export");
        verify(csvExportService).export(any(), eq("default"), eq("./export"));
    }

    @Test
    @DisplayName("parse triggers async enrichment when new statement is imported")
    void parse_triggersAsyncEnrichment(@TempDir Path tempDir) throws Exception {
        File file = Files.createFile(tempDir.resolve("test.csv")).toFile();
        when(instrumentService.getStatementType("HDFC_ACC")).thenReturn(Optional.of(StatementType.HDFC_ACC));

        Long newStmtId = 2L;
        Statement statement = Statement.builder().id(newStmtId).build();

        NormalizedTransaction newTxn = NormalizedTransaction.builder()
                .statementId(newStmtId)
                .datetime(LocalDateTime.parse("2024-09-01T10:00:00"))
                .amount(500.0)
                .direction(TxnDirection.DEBIT)
                .type(TxnType.PURCHASE)
                .counterparty("Swiggy")
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        DeduplicationResult cleanResult = new DeduplicationResult(
                List.of(newTxn),
                List.of(),
                List.of(),
                null
        );
        when(statementService.importStatement(eq(file), eq(FileType.DELIMITED), eq(StatementType.HDFC_ACC), eq("HDFC_ACC")))
                .thenReturn(new StatementImportResult(statement, cleanResult));
        when(reviewService.findPendingReviewTransaction(newStmtId)).thenReturn(List.of(newTxn));

        commands.parse(file, "HDFC_ACC");

        org.mockito.Mockito.verify(enrichmentService).enrichStatementAsync(newStmtId);
    }

    @Test
    @DisplayName("review displays bullet points for enriched items beneath transaction line")
    void review_displaysBulletPointsForEnrichedItems() throws Exception {
        Long stmtId = 1L;
        Long txnId = 10L;
        NormalizedTransaction txn = NormalizedTransaction.builder()
                .id(txnId)
                .statementId(stmtId)
                .amount(290.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.parse("2024-09-01T10:00:00"))
                .counterparty("SWIGGY")
                .mode(TxnMode.UPI)
                .type(TxnType.PURCHASE)
                .build();

        when(reviewService.findStatementOrDefaultToLatest(stmtId)).thenReturn(Optional.of(Statement.builder().id(stmtId).build()));
        when(reviewService.findPendingReviewTransaction(stmtId)).thenReturn(List.of(txn));
        when(reviewService.getTransaction(txnId)).thenReturn(Optional.of(txn));

        io.github.harshjoeyit.enrichment.model.TransactionItem item1 = io.github.harshjoeyit.enrichment.model.TransactionItem.builder()
                .id(1L)
                .transactionId(txnId)
                .itemName("All American Burger")
                .totalPrice(210.0)
                .outletName("Truffles")
                .build();
        io.github.harshjoeyit.enrichment.model.TransactionItem item2 = io.github.harshjoeyit.enrichment.model.TransactionItem.builder()
                .id(2L)
                .transactionId(txnId)
                .itemName("Peri Peri Fries")
                .totalPrice(80.0)
                .outletName("Truffles")
                .build();
        when(enrichmentService.getItemsForTransaction(txnId)).thenReturn(List.of(item1, item2));

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayInputStream in = new ByteArrayInputStream("q\n".getBytes());
        org.jline.terminal.Terminal terminal = org.jline.terminal.TerminalBuilder.builder()
                .streams(in, out)
                .build();

        @SuppressWarnings("unchecked")
        org.springframework.beans.factory.ObjectProvider<org.jline.terminal.Terminal> terminalProvider =
                org.mockito.Mockito.mock(org.springframework.beans.factory.ObjectProvider.class);
        when(terminalProvider.getObject()).thenReturn(terminal);
        org.springframework.test.util.ReflectionTestUtils.setField(commands, "terminalProvider", terminalProvider);

        commands.review(stmtId);

        String console = out.toString();
        assertThat(console)
                .contains("SWIGGY")
                .contains("- Truffles: All American Burger | ₹210.00")
                .contains("- Truffles: Peri Peri Fries | ₹80.00")
                .contains("[c/Enter] Categorize  [s] Split");
    }

    @Test
    @DisplayName("review auto-exits cleanly when all pending transactions get auto-resolved via new mapping rules")
    void review_whenAllPendingTxnsAutoResolved_printsMessageAndExitsCleanly() throws Exception {
        Long stmtId = 2L;
        Statement statement = Statement.builder().id(stmtId).build();
        when(reviewService.findStatementOrDefaultToLatest(stmtId)).thenReturn(Optional.of(statement));
        when(reviewService.autoResolvePendingTransactionsWithRules(stmtId)).thenReturn(3);
        when(reviewService.findPendingReviewTransaction(stmtId)).thenReturn(List.of());

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayInputStream in = new ByteArrayInputStream("".getBytes());
        org.jline.terminal.Terminal terminal = org.jline.terminal.TerminalBuilder.builder()
                .streams(in, out)
                .build();

        @SuppressWarnings("unchecked")
        org.springframework.beans.factory.ObjectProvider<org.jline.terminal.Terminal> terminalProvider =
                org.mockito.Mockito.mock(org.springframework.beans.factory.ObjectProvider.class);
        when(terminalProvider.getObject()).thenReturn(terminal);
        org.springframework.test.util.ReflectionTestUtils.setField(commands, "terminalProvider", terminalProvider);

        commands.review(stmtId);

        String console = out.toString();
        assertThat(console)
                .contains("✓ Per new mapping rules, 3 transaction(s) got auto-resolved for this statement.")
                .contains("All transactions are reviewed.");
    }

    @Test
    @DisplayName("review notifies and auto-skips transactions that were auto-resolved by earlier rule saves in the session")
    void review_whenEncounteringAutoResolvedTxn_notifiesAndAutoSkips() throws Exception {
        Long stmtId = 3L;
        Statement statement = Statement.builder().id(stmtId).build();
        when(reviewService.findStatementOrDefaultToLatest(stmtId)).thenReturn(Optional.of(statement));

        NormalizedTransaction txn1 = NormalizedTransaction.builder()
                .id(1L)
                .statementId(stmtId)
                .amount(100.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.parse("2024-09-01T10:00:00"))
                .counterparty("UBER")
                .mode(TxnMode.UPI)
                .reviewStatus(TxnReviewStatus.AUTO_REVIEWED)
                .type(TxnType.PURCHASE)
                .category(TxnCategory.TRAVEL)
                .build();

        NormalizedTransaction txn2 = NormalizedTransaction.builder()
                .id(2L)
                .statementId(stmtId)
                .amount(200.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.parse("2024-09-01T11:00:00"))
                .counterparty("AMAZON")
                .mode(TxnMode.UPI)
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        when(reviewService.findPendingReviewTransaction(stmtId)).thenReturn(List.of(txn1, txn2));
        when(reviewService.getTransaction(1L)).thenReturn(Optional.of(txn1));
        when(reviewService.getTransaction(2L)).thenReturn(Optional.of(txn2));

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayInputStream in = new ByteArrayInputStream("q\n".getBytes());
        org.jline.terminal.Terminal terminal = org.jline.terminal.TerminalBuilder.builder()
                .streams(in, out)
                .build();

        @SuppressWarnings("unchecked")
        org.springframework.beans.factory.ObjectProvider<org.jline.terminal.Terminal> terminalProvider =
                org.mockito.Mockito.mock(org.springframework.beans.factory.ObjectProvider.class);
        when(terminalProvider.getObject()).thenReturn(terminal);
        org.springframework.test.util.ReflectionTestUtils.setField(commands, "terminalProvider", terminalProvider);

        commands.review(stmtId);

        String console = out.toString();
        assertThat(console)
                .contains("⏩ Skipping [1/2] UBER")
                .contains("auto-reviewed per rule as PURCHASE / TRAVEL")
                .contains("[2/2]")
                .contains("AMAZON");
    }

    @Test
    @DisplayName("review skips auto-reviewed transactions backward symmetrically when navigating Prev")
    void review_skipsAutoReviewedTransactionsBackward_symmetricPrev() throws Exception {
        Long stmtId = 100L;
        Statement statement = Statement.builder().id(stmtId).build();
        when(reviewService.findStatementOrDefaultToLatest(stmtId)).thenReturn(Optional.of(statement));
        when(reviewService.autoResolvePendingTransactionsWithRules(stmtId)).thenReturn(0);

        NormalizedTransaction txn1 = NormalizedTransaction.builder()
                .id(1L)
                .statementId(stmtId)
                .amount(100.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.parse("2024-09-01T10:00:00"))
                .counterparty("UBER")
                .mode(TxnMode.UPI)
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        NormalizedTransaction txn2 = NormalizedTransaction.builder()
                .id(2L)
                .statementId(stmtId)
                .amount(150.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.parse("2024-09-01T11:00:00"))
                .counterparty("UBER")
                .mode(TxnMode.UPI)
                .reviewStatus(TxnReviewStatus.AUTO_REVIEWED)
                .type(TxnType.PURCHASE)
                .category(TxnCategory.TRAVEL)
                .build();

        NormalizedTransaction txn3 = NormalizedTransaction.builder()
                .id(3L)
                .statementId(stmtId)
                .amount(200.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.parse("2024-09-01T12:00:00"))
                .counterparty("AMAZON")
                .mode(TxnMode.UPI)
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        when(reviewService.findPendingReviewTransaction(stmtId)).thenReturn(List.of(txn1, txn2, txn3));
        when(reviewService.getTransaction(1L)).thenReturn(Optional.of(txn1));
        when(reviewService.getTransaction(2L)).thenReturn(Optional.of(txn2));
        when(reviewService.getTransaction(3L)).thenReturn(Optional.of(txn3));

        // At txn1, press 'n' (Next) -> forward skip txn2 -> lands at txn3.
        // At txn3, press 'p' (Prev) -> backward skip txn2 -> lands at txn1.
        // At txn1, press 'q' (Quit).
        ByteArrayOutputStream out = mockTerminalInput("npq");

        commands.review(stmtId);

        String console = out.toString();
        assertThat(console)
                .contains("⏩ Skipping [2/3] UBER")
                .contains("⏪ Skipping [2/3] UBER")
                .contains("[3/3]")
                .contains("AMAZON")
                .contains("✓ Progress saved");
    }

    @Test
    @DisplayName("review navigation: pressing prev at the first transaction outputs boundary message and stays")
    void review_navigation_atFirstTransaction_prevOutputsBoundaryMessageAndStays() throws Exception {
        Long stmtId = 101L;
        Statement statement = Statement.builder().id(stmtId).build();
        when(reviewService.findStatementOrDefaultToLatest(stmtId)).thenReturn(Optional.of(statement));
        when(reviewService.autoResolvePendingTransactionsWithRules(stmtId)).thenReturn(0);

        NormalizedTransaction txn1 = NormalizedTransaction.builder()
                .id(1L)
                .statementId(stmtId)
                .amount(100.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.parse("2024-09-01T10:00:00"))
                .counterparty("UBER")
                .mode(TxnMode.UPI)
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        NormalizedTransaction txn2 = NormalizedTransaction.builder()
                .id(2L)
                .statementId(stmtId)
                .amount(200.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.parse("2024-09-01T11:00:00"))
                .counterparty("AMAZON")
                .mode(TxnMode.UPI)
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        when(reviewService.findPendingReviewTransaction(stmtId)).thenReturn(List.of(txn1, txn2));
        when(reviewService.getTransaction(1L)).thenReturn(Optional.of(txn1));

        ByteArrayOutputStream out = mockTerminalInput("pq");

        commands.review(stmtId);

        String console = out.toString();
        assertThat(console)
                .contains("[1/2]")
                .contains("UBER")
                .contains("Already at the first transaction")
                .contains("✓ Progress saved");
    }

    @Test
    @DisplayName("review navigation: skips multiple consecutive auto-reviewed transactions symmetrically")
    void review_navigation_multipleConsecutiveAutoReviewed_skipsSymmetricallyBothDirections() throws Exception {
        Long stmtId = 102L;
        Statement statement = Statement.builder().id(stmtId).build();
        when(reviewService.findStatementOrDefaultToLatest(stmtId)).thenReturn(Optional.of(statement));
        when(reviewService.autoResolvePendingTransactionsWithRules(stmtId)).thenReturn(0);

        NormalizedTransaction txn1 = NormalizedTransaction.builder()
                .id(1L)
                .statementId(stmtId)
                .amount(100.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.parse("2024-09-01T10:00:00"))
                .counterparty("UBER")
                .mode(TxnMode.UPI)
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        NormalizedTransaction txn2 = NormalizedTransaction.builder()
                .id(2L)
                .statementId(stmtId)
                .amount(50.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.parse("2024-09-01T10:30:00"))
                .counterparty("COFFEE")
                .mode(TxnMode.UPI)
                .reviewStatus(TxnReviewStatus.AUTO_REVIEWED)
                .type(TxnType.PURCHASE)
                .category(TxnCategory.FOOD)
                .build();

        NormalizedTransaction txn3 = NormalizedTransaction.builder()
                .id(3L)
                .statementId(stmtId)
                .amount(75.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.parse("2024-09-01T11:00:00"))
                .counterparty("SNACKS")
                .mode(TxnMode.UPI)
                .reviewStatus(TxnReviewStatus.AUTO_REVIEWED)
                .type(TxnType.PURCHASE)
                .category(TxnCategory.FOOD)
                .build();

        NormalizedTransaction txn4 = NormalizedTransaction.builder()
                .id(4L)
                .statementId(stmtId)
                .amount(200.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.parse("2024-09-01T12:00:00"))
                .counterparty("AMAZON")
                .mode(TxnMode.UPI)
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        when(reviewService.findPendingReviewTransaction(stmtId)).thenReturn(List.of(txn1, txn2, txn3, txn4));
        when(reviewService.getTransaction(1L)).thenReturn(Optional.of(txn1));
        when(reviewService.getTransaction(2L)).thenReturn(Optional.of(txn2));
        when(reviewService.getTransaction(3L)).thenReturn(Optional.of(txn3));
        when(reviewService.getTransaction(4L)).thenReturn(Optional.of(txn4));

        ByteArrayOutputStream out = mockTerminalInput("npq");

        commands.review(stmtId);

        String console = out.toString();
        assertThat(console)
                .contains("⏩ Skipping [2/4] COFFEE")
                .contains("⏩ Skipping [3/4] SNACKS")
                .contains("[4/4]")
                .contains("AMAZON")
                .contains("⏪ Skipping [3/4] SNACKS")
                .contains("⏪ Skipping [2/4] COFFEE")
                .contains("[1/4]")
                .contains("UBER");
    }

    @Test
    @DisplayName("review navigation: when all preceding transactions are auto-reviewed, prev notifies boundary and does not underflow")
    void review_navigation_whenAllPrecedingTxnsAutoReviewed_prevNotifiesAndStays() throws Exception {
        Long stmtId = 103L;
        Statement statement = Statement.builder().id(stmtId).build();
        when(reviewService.findStatementOrDefaultToLatest(stmtId)).thenReturn(Optional.of(statement));
        when(reviewService.autoResolvePendingTransactionsWithRules(stmtId)).thenReturn(0);

        NormalizedTransaction txn1 = NormalizedTransaction.builder()
                .id(1L)
                .statementId(stmtId)
                .amount(100.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.parse("2024-09-01T10:00:00"))
                .counterparty("UBER")
                .mode(TxnMode.UPI)
                .reviewStatus(TxnReviewStatus.AUTO_REVIEWED)
                .type(TxnType.PURCHASE)
                .category(TxnCategory.TRAVEL)
                .build();

        NormalizedTransaction txn2 = NormalizedTransaction.builder()
                .id(2L)
                .statementId(stmtId)
                .amount(150.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.parse("2024-09-01T11:00:00"))
                .counterparty("LYFT")
                .mode(TxnMode.UPI)
                .reviewStatus(TxnReviewStatus.AUTO_REVIEWED)
                .type(TxnType.PURCHASE)
                .category(TxnCategory.TRAVEL)
                .build();

        NormalizedTransaction txn3 = NormalizedTransaction.builder()
                .id(3L)
                .statementId(stmtId)
                .amount(200.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.parse("2024-09-01T12:00:00"))
                .counterparty("AMAZON")
                .mode(TxnMode.UPI)
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        when(reviewService.findPendingReviewTransaction(stmtId)).thenReturn(List.of(txn1, txn2, txn3));
        when(reviewService.getTransaction(1L)).thenReturn(Optional.of(txn1));
        when(reviewService.getTransaction(2L)).thenReturn(Optional.of(txn2));
        when(reviewService.getTransaction(3L)).thenReturn(Optional.of(txn3));

        ByteArrayOutputStream out = mockTerminalInput("pq");

        commands.review(stmtId);

        String console = out.toString();
        assertThat(console)
                .contains("⏩ Skipping [1/3] UBER")
                .contains("⏩ Skipping [2/3] LYFT")
                .contains("[3/3]")
                .contains("AMAZON")
                .contains("Already at the first pending transaction")
                .contains("✓ Progress saved");
    }

    @Test
    @DisplayName("review navigation: stepping through to end completes review cleanly")
    void review_navigation_steppingThroughToEnd_printsReviewCompleted() throws Exception {
        Long stmtId = 104L;
        Statement statement = Statement.builder().id(stmtId).build();
        when(reviewService.findStatementOrDefaultToLatest(stmtId)).thenReturn(Optional.of(statement));
        when(reviewService.autoResolvePendingTransactionsWithRules(stmtId)).thenReturn(0);

        NormalizedTransaction txn1 = NormalizedTransaction.builder()
                .id(1L)
                .statementId(stmtId)
                .amount(100.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.parse("2024-09-01T10:00:00"))
                .counterparty("UBER")
                .mode(TxnMode.UPI)
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        NormalizedTransaction txn2 = NormalizedTransaction.builder()
                .id(2L)
                .statementId(stmtId)
                .amount(200.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.parse("2024-09-01T11:00:00"))
                .counterparty("AMAZON")
                .mode(TxnMode.UPI)
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        when(reviewService.findPendingReviewTransaction(stmtId)).thenReturn(List.of(txn1, txn2));
        when(reviewService.getTransaction(1L)).thenReturn(Optional.of(txn1));
        when(reviewService.getTransaction(2L)).thenReturn(Optional.of(txn2));

        ByteArrayOutputStream out = mockTerminalInput("nn");

        commands.review(stmtId);

        String console = out.toString();
        assertThat(console)
                .contains("Skip to next")
                .contains("[2/2]")
                .contains("✓ Review completed")
                .doesNotContain("transactions pending to be reviewed");
    }

    @Test
    @DisplayName("review navigation: quitting midway prints saved progress and pending count")
    void review_navigation_earlyQuit_printsSavedProgressAndPendingCount() throws Exception {
        Long stmtId = 105L;
        Statement statement = Statement.builder().id(stmtId).build();
        when(reviewService.findStatementOrDefaultToLatest(stmtId)).thenReturn(Optional.of(statement));
        when(reviewService.autoResolvePendingTransactionsWithRules(stmtId)).thenReturn(0);

        NormalizedTransaction txn1 = NormalizedTransaction.builder()
                .id(1L)
                .statementId(stmtId)
                .amount(100.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.parse("2024-09-01T10:00:00"))
                .counterparty("UBER")
                .mode(TxnMode.UPI)
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        NormalizedTransaction txn2 = NormalizedTransaction.builder()
                .id(2L)
                .statementId(stmtId)
                .amount(200.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.parse("2024-09-01T11:00:00"))
                .counterparty("AMAZON")
                .mode(TxnMode.UPI)
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        NormalizedTransaction txn3 = NormalizedTransaction.builder()
                .id(3L)
                .statementId(stmtId)
                .amount(300.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.parse("2024-09-01T12:00:00"))
                .counterparty("NETFLIX")
                .mode(TxnMode.UPI)
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        when(reviewService.findPendingReviewTransaction(stmtId)).thenReturn(List.of(txn1, txn2, txn3));
        when(reviewService.getTransaction(1L)).thenReturn(Optional.of(txn1));
        when(reviewService.getTransaction(2L)).thenReturn(Optional.of(txn2));

        ByteArrayOutputStream out = mockTerminalInput("nq");

        commands.review(stmtId);

        String console = out.toString();
        assertThat(console)
                .contains("[1/3]")
                .contains("[2/3]")
                .contains("✓ Progress saved")
                .contains("⌛ [2/3] transactions pending to be reviewed");
    }

    private ByteArrayOutputStream mockTerminalInput(String input) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayInputStream in = new ByteArrayInputStream(input.getBytes());
        org.jline.terminal.Terminal terminal = org.jline.terminal.TerminalBuilder.builder()
                .streams(in, out)
                .build();

        @SuppressWarnings("unchecked")
        org.springframework.beans.factory.ObjectProvider<org.jline.terminal.Terminal> terminalProvider =
                org.mockito.Mockito.mock(org.springframework.beans.factory.ObjectProvider.class);
        when(terminalProvider.getObject()).thenReturn(terminal);
        org.springframework.test.util.ReflectionTestUtils.setField(commands, "terminalProvider", terminalProvider);
        return out;
    }

    @Test
    @DisplayName("buildTxnTypeOptions for CREDIT excludes debit-only types and includes permitted credit types")
    void buildTxnTypeOptions_credit_filtersCorrectly() {
        List<String> optionValues = commands.buildTxnTypeOptions(TxnDirection.CREDIT).stream()
                .map(org.springframework.shell.component.support.SelectorItem::getItem)
                .toList();

        assertThat(optionValues)
                .containsExactlyInAnyOrder(
                        "REFUND",
                        "SALARY",
                        "INTEREST",
                        "BORROW",
                        "LEND_REPAYMENT",
                        "SELF_ACCOUNT_TRANSFER",
                        "SWEEP_IN"
                )
                .doesNotContain(
                        "PURCHASE",
                        "LEND",
                        "CREDIT_CARD_BILL_PAYMENT",
                        "BORROW_REPAYMENT",
                        "INVESTMENT",
                        "INTEREST_REV_ON_SWEEP_IN"
                );
    }

    @Test
    @DisplayName("buildTxnTypeOptions for DEBIT includes permitted debit types and excludes credit-only types")
    void buildTxnTypeOptions_debit_filtersCorrectly() {
        List<String> optionValues = commands.buildTxnTypeOptions(TxnDirection.DEBIT).stream()
                .map(org.springframework.shell.component.support.SelectorItem::getItem)
                .toList();

        assertThat(optionValues)
                .containsExactlyInAnyOrder(
                        "PURCHASE",
                        "CREDIT_CARD_BILL_PAYMENT",
                        "LEND",
                        "BORROW_REPAYMENT",
                        "SELF_ACCOUNT_TRANSFER",
                        "INVESTMENT",
                        "INTEREST_REV_ON_SWEEP_IN"
                )
                .doesNotContain(
                        "REFUND",
                        "SALARY",
                        "INTEREST",
                        "BORROW",
                        "LEND_REPAYMENT",
                        "SWEEP_IN"
                );
    }

    @Test
    @DisplayName("listStatements when no statements found instructs user to use import command")
    void listStatements_whenEmpty_returnsPromptToImport() {
        when(statementService.getStatementSummaries(3)).thenReturn(List.of());

        String output = commands.listStatements(3);

        assertThat(output).isEqualTo("No statements found. Use 'import' command to import a statement.");
    }

    @Test
    @DisplayName("importStatement method has Command annotation with command='import' and alias='parse'")
    void importStatement_hasCommandAnnotationWithImportAndParseAlias() throws Exception {
        var method = StatementCommands.class.getMethod("importStatement", File.class, String.class);
        org.springframework.shell.command.annotation.Command annotation =
                method.getAnnotation(org.springframework.shell.command.annotation.Command.class);

        assertThat(annotation).isNotNull();
        assertThat(annotation.command()).containsExactly("import");
        assertThat(annotation.alias()).containsExactly("parse");
    }

    @Test
    @DisplayName("review saving rule with 'n' sets autoReview = false")
    void review_saveRule_whenAutoResolveDeclined_savesWithAutoReviewFalse() throws Exception {
        Long stmtId = 201L;
        Long txnId = 11L;
        NormalizedTransaction txn = NormalizedTransaction.builder()
                .id(txnId)
                .statementId(stmtId)
                .amount(350.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.parse("2024-09-01T10:00:00"))
                .counterparty("SWIGGY")
                .counterpartyId("swiggy@upi")
                .mode(TxnMode.UPI)
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        when(reviewService.findStatementOrDefaultToLatest(stmtId)).thenReturn(Optional.of(Statement.builder().id(stmtId).build()));
        when(reviewService.findPendingReviewTransaction(stmtId)).thenReturn(List.of(txn));
        when(reviewService.getTransaction(txnId)).thenReturn(Optional.of(txn));
        when(reviewService.findExistingRule("swiggy@upi", "SWIGGY")).thenReturn(Optional.empty());

        when(promptHelper.promptSelectSingleItem(eq("Save rule by:"), any(), eq(5), any(), any(), any()))
                .thenReturn(Optional.of(SaveRule.SaveRuleByType.COUNTERPARTY_ID));
        when(promptHelper.promptSelectSingleItem(eq("Select type:"), any(), eq(5), any(), any(), any()))
                .thenReturn(Optional.of("PURCHASE"));
        when(promptHelper.promptSelectSingleItem(eq("Select category:"), any(), eq(5), any(), any(), any()))
                .thenReturn(Optional.of("FOOD"));
        when(promptHelper.promptString(eq("? Auto-resolve matching transactions silently in future? (Y/n)"), eq("Y"), any(), any(), any()))
                .thenReturn(Optional.of("n"));

        ByteArrayOutputStream out = mockTerminalInput("r");

        commands.review(stmtId);

        ArgumentCaptor<SaveRule> saveRuleCaptor = ArgumentCaptor.forClass(SaveRule.class);
        verify(reviewService).saveRuleAndAutoResolve(
                eq(txnId), saveRuleCaptor.capture(), eq(TxnType.PURCHASE), eq(TxnCategory.FOOD), eq(false));
        assertThat(saveRuleCaptor.getValue().isAutoReview()).isFalse();
        assertThat(saveRuleCaptor.getValue().getId()).isEqualTo("swiggy@upi");
        assertThat(out.toString())
                .contains("✓ Rule saved")
                .contains("[auto-resolve: off]");
    }

    @Test
    @DisplayName("review saving rule defaults autoReview = true when user accepts default Y")
    void review_saveRule_whenAutoResolveAccepted_savesWithAutoReviewTrue() throws Exception {
        Long stmtId = 202L;
        Long txnId = 12L;
        NormalizedTransaction txn = NormalizedTransaction.builder()
                .id(txnId)
                .statementId(stmtId)
                .amount(150.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.parse("2024-09-01T10:00:00"))
                .counterparty("UBER")
                .mode(TxnMode.UPI)
                .type(TxnType.PURCHASE)
                .category(TxnCategory.TRAVEL)
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        when(reviewService.findStatementOrDefaultToLatest(stmtId)).thenReturn(Optional.of(Statement.builder().id(stmtId).build()));
        when(reviewService.findPendingReviewTransaction(stmtId)).thenReturn(List.of(txn));
        when(reviewService.getTransaction(txnId)).thenReturn(Optional.of(txn));
        when(reviewService.findExistingRule(null, "UBER")).thenReturn(Optional.empty());
        when(promptHelper.promptString(eq("? Auto-resolve matching transactions silently in future? (Y/n)"), eq("Y"), any(), any(), any()))
                .thenReturn(Optional.of("Y"));

        ByteArrayOutputStream out = mockTerminalInput("r");

        commands.review(stmtId);

        ArgumentCaptor<SaveRule> saveRuleCaptor = ArgumentCaptor.forClass(SaveRule.class);
        verify(reviewService).saveRuleAndAutoResolve(
                eq(txnId), saveRuleCaptor.capture(), eq(TxnType.PURCHASE), eq(TxnCategory.TRAVEL), eq(false));
        assertThat(saveRuleCaptor.getValue().isAutoReview()).isTrue();
        assertThat(out.toString())
                .contains("✓ Rule saved")
                .contains("[auto-resolve: on]");
    }

    @Test
    @DisplayName("review Enter on pre-categorized transaction displays ✅, confirms, and advances")
    void review_preCategorizedTransaction_enterConfirmsAndAdvances() throws Exception {
        Long stmtId = 203L;
        Long txnId = 13L;
        NormalizedTransaction txn = NormalizedTransaction.builder()
                .id(txnId)
                .statementId(stmtId)
                .amount(420.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.parse("2024-09-01T10:00:00"))
                .counterparty("SWIGGY")
                .mode(TxnMode.UPI)
                .type(TxnType.PURCHASE)
                .category(TxnCategory.FOOD)
                .reviewRemarks("Lunch order")
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        when(reviewService.findStatementOrDefaultToLatest(stmtId)).thenReturn(Optional.of(Statement.builder().id(stmtId).build()));
        when(reviewService.findPendingReviewTransaction(stmtId)).thenReturn(List.of(txn));
        when(reviewService.getTransaction(txnId)).thenReturn(Optional.of(txn));

        ByteArrayOutputStream out = mockTerminalInput("\n");

        commands.review(stmtId);

        verify(reviewService).resolveTransaction(txnId, TxnType.PURCHASE, TxnCategory.FOOD, "Lunch order", null);
        String console = out.toString();
        assertThat(console)
                .contains("[1/1] ✅")
                .contains("PURCHASE | FOOD | Lunch order")
                .contains("[Enter] Confirm  [c] Change Category  [s] Split  [r] Save Rule  [n/→] Next  [p/←] Prev  [q] Quit")
                .contains("✓ Resolved")
                .contains("✓ Review completed");
    }

    @Test
    @DisplayName("review displays pre-categorized transaction with remarks truncated to 15 characters")
    void review_preCategorizedTransaction_truncatesLongRemarks() throws Exception {
        Long stmtId = 206L;
        Long txnId = 16L;
        NormalizedTransaction txn = NormalizedTransaction.builder()
                .id(txnId)
                .statementId(stmtId)
                .amount(300.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.parse("2024-09-01T10:00:00"))
                .counterparty("DEVEERAMMA GID")
                .mode(TxnMode.UPI)
                .type(TxnType.PURCHASE)
                .category(TxnCategory.FUN_AND_PLAY)
                .reviewRemarks("Badminton court with 4 friends")
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        when(reviewService.findStatementOrDefaultToLatest(stmtId)).thenReturn(Optional.of(Statement.builder().id(stmtId).build()));
        when(reviewService.findPendingReviewTransaction(stmtId)).thenReturn(List.of(txn));
        when(reviewService.getTransaction(txnId)).thenReturn(Optional.of(txn));

        ByteArrayOutputStream out = mockTerminalInput("\n");

        commands.review(stmtId);

        String console = out.toString();
        assertThat(console)
                .contains("[1/1] ✅")
                .contains("PURCHASE | FUN_AND_PLAY | Badminton co...")
                .contains("✓ Resolved");
    }

    @Test
    @DisplayName("review 'c' on pre-categorized transaction allows overriding category")
    void review_preCategorizedTransaction_cOverridesCategory() throws Exception {
        Long stmtId = 204L;
        Long txnId = 14L;
        NormalizedTransaction txn = NormalizedTransaction.builder()
                .id(txnId)
                .statementId(stmtId)
                .amount(999.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.parse("2024-09-01T10:00:00"))
                .counterparty("AMAZON")
                .mode(TxnMode.UPI)
                .type(TxnType.PURCHASE)
                .category(TxnCategory.FOOD)
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        when(reviewService.findStatementOrDefaultToLatest(stmtId)).thenReturn(Optional.of(Statement.builder().id(stmtId).build()));
        when(reviewService.findPendingReviewTransaction(stmtId)).thenReturn(List.of(txn));
        when(reviewService.getTransaction(txnId)).thenReturn(Optional.of(txn));

        when(promptHelper.promptSelectSingleItem(eq("Select type:"), any(), eq(5), any(), any(), any()))
                .thenReturn(Optional.of("PURCHASE"));
        when(promptHelper.promptSelectSingleItem(eq("Select category:"), any(), eq(5), any(), any(), any()))
                .thenReturn(Optional.of("SHOPPING"));
        when(promptHelper.promptString(eq("Review remarks (optional):"), eq(null), any(), any(), any()))
                .thenReturn(Optional.of("Electronics"));

        ByteArrayOutputStream out = mockTerminalInput("c");

        commands.review(stmtId);

        verify(reviewService).resolveTransaction(txnId, TxnType.PURCHASE, TxnCategory.SHOPPING, "Electronics", null);
        String console = out.toString();
        assertThat(console)
                .contains("[1/1] ✅")
                .contains("✓ Resolved")
                .contains("✓ Review completed");
    }

    @Test
    @DisplayName("review Enter on uncategorized transaction opens categorization flow without ✅")
    void review_uncategorizedTransaction_enterOpensCategorization() throws Exception {
        Long stmtId = 205L;
        Long txnId = 15L;
        NormalizedTransaction txn = NormalizedTransaction.builder()
                .id(txnId)
                .statementId(stmtId)
                .amount(250.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.parse("2024-09-01T10:00:00"))
                .counterparty("LOCAL SHOP")
                .mode(TxnMode.UPI)
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        when(reviewService.findStatementOrDefaultToLatest(stmtId)).thenReturn(Optional.of(Statement.builder().id(stmtId).build()));
        when(reviewService.findPendingReviewTransaction(stmtId)).thenReturn(List.of(txn));
        when(reviewService.getTransaction(txnId)).thenReturn(Optional.of(txn));

        when(promptHelper.promptSelectSingleItem(eq("Select type:"), any(), eq(5), any(), any(), any()))
                .thenReturn(Optional.of("PURCHASE"));
        when(promptHelper.promptSelectSingleItem(eq("Select category:"), any(), eq(5), any(), any(), any()))
                .thenReturn(Optional.of("MISCELLANEOUS"));
        when(promptHelper.promptString(eq("Review remarks (optional):"), eq(null), any(), any(), any()))
                .thenReturn(Optional.empty());

        ByteArrayOutputStream out = mockTerminalInput("\r");

        commands.review(stmtId);

        verify(reviewService).resolveTransaction(txnId, TxnType.PURCHASE, TxnCategory.MISCELLANEOUS, null, null);
        String console = out.toString();
        assertThat(console)
                .doesNotContain("✅")
                .doesNotContain("| null")
                .contains("[c/Enter] Categorize  [s] Split  [r] Save Rule  [n/→] Next  [p/←] Prev  [q] Quit")
                .contains("✓ Resolved");
    }

    @Test
    @DisplayName("review when enrichment failed prompts with clean error and dismisses on CONTINUE")
    void review_whenEnrichmentFailed_promptsAndDismissesOnContinue() throws Exception {
        Long stmtId = 1L;
        Long txnId = 10L;
        NormalizedTransaction txn = NormalizedTransaction.builder()
                .id(txnId)
                .statementId(stmtId)
                .amount(200.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.parse("2024-09-01T10:00:00"))
                .counterparty("LOCAL SHOP")
                .mode(TxnMode.UPI)
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        when(reviewService.findStatementOrDefaultToLatest(stmtId)).thenReturn(Optional.of(Statement.builder().id(stmtId).build()));
        when(reviewService.findPendingReviewTransaction(stmtId)).thenReturn(List.of(txn));
        when(reviewService.getTransaction(txnId)).thenReturn(Optional.of(txn));

        when(enrichmentService.isEnabled()).thenReturn(true);
        when(enrichmentService.getStatus(stmtId)).thenReturn(io.github.harshjoeyit.enrichment.model.EnrichmentStatus.FAILED);
        when(enrichmentService.getErrorMessage(stmtId)).thenReturn("Connection timed out (read timed out)");

        when(promptHelper.promptSelectSingleItem(
                eq("⚠️ Email enrichment failed (Connection timed out (read timed out)):"),
                any(),
                eq(2),
                any(),
                any(),
                any()
        )).thenReturn(Optional.of("CONTINUE"));

        mockTerminalInput("q\n");

        commands.review(stmtId);

        verify(enrichmentService).dismissFailure(stmtId);
    }

    @Test
    @DisplayName("review skips failure prompt when failure was already dismissed in current session")
    void review_whenEnrichmentFailedAndAlreadyDismissed_skipsPrompt() throws Exception {
        Long stmtId = 1L;
        Long txnId = 10L;
        NormalizedTransaction txn = NormalizedTransaction.builder()
                .id(txnId)
                .statementId(stmtId)
                .amount(200.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.parse("2024-09-01T10:00:00"))
                .counterparty("LOCAL SHOP")
                .mode(TxnMode.UPI)
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        when(reviewService.findStatementOrDefaultToLatest(stmtId)).thenReturn(Optional.of(Statement.builder().id(stmtId).build()));
        when(reviewService.findPendingReviewTransaction(stmtId)).thenReturn(List.of(txn));
        when(reviewService.getTransaction(txnId)).thenReturn(Optional.of(txn));

        when(enrichmentService.isEnabled()).thenReturn(true);
        when(enrichmentService.getStatus(stmtId)).thenReturn(io.github.harshjoeyit.enrichment.model.EnrichmentStatus.FAILED);
        when(enrichmentService.isFailureDismissed(stmtId)).thenReturn(true);

        mockTerminalInput("q\n");

        commands.review(stmtId);

        org.mockito.Mockito.verifyNoInteractions(promptHelper);
        org.mockito.Mockito.verify(enrichmentService, org.mockito.Mockito.never()).dismissFailure(stmtId);
    }

    @Test
    @DisplayName("review when enrichment failed and RETRY selected retries and waits for completion")
    void review_whenEnrichmentFailedAndRetrySelected_retriesAndWaits() throws Exception {
        Long stmtId = 1L;
        Long txnId = 10L;
        NormalizedTransaction txn = NormalizedTransaction.builder()
                .id(txnId)
                .statementId(stmtId)
                .amount(200.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.parse("2024-09-01T10:00:00"))
                .counterparty("SWIGGY")
                .mode(TxnMode.UPI)
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        when(reviewService.findStatementOrDefaultToLatest(stmtId)).thenReturn(Optional.of(Statement.builder().id(stmtId).build()));
        when(reviewService.findPendingReviewTransaction(stmtId)).thenReturn(List.of(txn));
        when(reviewService.getTransaction(txnId)).thenReturn(Optional.of(txn));

        when(enrichmentService.isEnabled()).thenReturn(true);
        when(enrichmentService.getStatus(stmtId)).thenReturn(
                io.github.harshjoeyit.enrichment.model.EnrichmentStatus.FAILED,
                io.github.harshjoeyit.enrichment.model.EnrichmentStatus.IN_PROGRESS,
                io.github.harshjoeyit.enrichment.model.EnrichmentStatus.COMPLETED
        );
        when(enrichmentService.getErrorMessage(stmtId)).thenReturn("Email connection timed out");
        when(enrichmentService.isFailureDismissed(stmtId)).thenReturn(false);

        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<List<org.springframework.shell.component.support.SelectorItem<String>>> optionsCaptor =
                org.mockito.ArgumentCaptor.forClass(List.class);

        when(promptHelper.promptSelectSingleItem(
                eq("⚠️ Email enrichment failed (Email connection timed out):"),
                optionsCaptor.capture(),
                eq(2),
                any(),
                any(),
                any()
        )).thenReturn(Optional.of("RETRY"));

        ByteArrayOutputStream out = mockTerminalInput("q\n");

        commands.review(stmtId);

        assertThat(optionsCaptor.getValue())
                .extracting(org.springframework.shell.component.support.SelectorItem::getName)
                .containsExactly("Continue review without enrichment", "Retry enrichment");
        verify(enrichmentService).retryEnrichment(stmtId);
        assertThat(out.toString()).contains("✓ Email enrichment completed successfully");
    }

    @Test
    @DisplayName("listStatements renders Enrichment column in table")
    void listStatements_rendersEnrichmentColumn() {
        Statement stmt = Statement.builder()
                .id(1L)
                .instrumentId("HDFC_ACC")
                .filePath("/path/stmt.csv")
                .createdAt(LocalDateTime.parse("2024-09-01T10:00:00"))
                .reviewStatus(StatementReviewStatus.PENDING_REVIEW)
                .enrichmentStatus(io.github.harshjoeyit.enrichment.model.EnrichmentStatus.COMPLETED)
                .build();

        StatementService.StatementSummary summary = new StatementService.StatementSummary(stmt, 5, 2);
        when(statementService.getStatementSummaries(3)).thenReturn(List.of(summary));

        String rendered = commands.listStatements(3);

        assertThat(rendered)
                .contains("Enrichment")
                .contains("COMPLETED");
    }

    @Test
    @DisplayName("parse guides user to instrument-add when no instruments exist")
    void parse_whenNoInstrumentsConfigured_guidesUserToInstrumentAdd(@TempDir Path tempDir) throws Exception {
        File file = Files.createFile(tempDir.resolve("stmt.csv")).toFile();
        when(instrumentService.getStatementType("hdfc-acc")).thenReturn(Optional.empty());
        when(instrumentService.getAllInstruments()).thenReturn(List.of());

        String output = commands.parse(file, "hdfc-acc");

        assertThat(output).contains("No instruments configured").contains("instrument-add");
    }

    @Test
    @DisplayName("parse guides user to instruments/instrument-add when instrument ID is unknown")
    void parse_whenUnknownInstrumentAndOthersExist_guidesUserToInstrumentsList(@TempDir Path tempDir) throws Exception {
        File file = Files.createFile(tempDir.resolve("stmt.csv")).toFile();
        when(instrumentService.getStatementType("missing-id")).thenReturn(Optional.empty());
        when(instrumentService.getAllInstruments()).thenReturn(List.of(
                io.github.harshjoeyit.core.model.Instrument.builder().id("hdfc-acc").build()
        ));

        String output = commands.parse(file, "missing-id");

        assertThat(output).contains("Unknown instrument 'missing-id'").contains("instruments").contains("instrument-add");
    }

    @Test
    @DisplayName("importStatement detects PDF magic bytes and routes to FileType.PDF")
    void parse_whenPdfFile_routesWithFileTypePdf(@TempDir Path tempDir) throws Exception {
        File pdfFile = tempDir.resolve("icici.pdf").toFile();
        Files.write(pdfFile.toPath(), "%PDF-1.4\n...".getBytes());
        when(instrumentService.getStatementType("icici-cc")).thenReturn(Optional.of(StatementType.ICICI_CC));

        NormalizedTransaction txn = NormalizedTransaction.builder()
                .datetime(LocalDateTime.of(2024, 4, 1, 0, 0))
                .amount(300.0)
                .direction(TxnDirection.DEBIT)
                .type(TxnType.PURCHASE)
                .mode(TxnMode.CREDIT_CARD)
                .counterparty("ZOMATO")
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();
        Statement saved = Statement.builder().id(10L).fileType(FileType.PDF).instrumentId("icici-cc").build();
        DeduplicationResult dedup = new DeduplicationResult(List.of(txn), List.of(), List.of(), null);
        when(statementService.importStatement(pdfFile, FileType.PDF, StatementType.ICICI_CC, "icici-cc", null))
                .thenReturn(new StatementImportResult(saved, dedup));

        String output = commands.parse(pdfFile, "icici-cc");

        verify(statementService).importStatement(pdfFile, FileType.PDF, StatementType.ICICI_CC, "icici-cc", null);
        verify(enrichmentService).enrichStatementAsync(10L);
        assertThat(output).contains("Parsed 1 transactions from icici.pdf (ICICI_CC).");
    }

    @Test
    @DisplayName("importStatement detects PDF magic bytes and routes BOB_ACC to FileType.PDF")
    void parse_whenBobPdfFile_routesWithFileTypePdf(@TempDir Path tempDir) throws Exception {
        File pdfFile = tempDir.resolve("bob.pdf").toFile();
        Files.write(pdfFile.toPath(), "%PDF-1.4\n...".getBytes());
        when(instrumentService.getStatementType("bob-acc")).thenReturn(Optional.of(StatementType.BOB_ACC));

        NormalizedTransaction txn = NormalizedTransaction.builder()
                .datetime(LocalDateTime.of(2025, 7, 6, 22, 8, 10))
                .amount(85.0)
                .direction(TxnDirection.DEBIT)
                .mode(TxnMode.UPI)
                .counterparty("amazon@rapl")
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();
        Statement saved = Statement.builder().id(12L).fileType(FileType.PDF).instrumentId("bob-acc").build();
        DeduplicationResult dedup = new DeduplicationResult(List.of(txn), List.of(), List.of(), null);
        when(statementService.importStatement(pdfFile, FileType.PDF, StatementType.BOB_ACC, "bob-acc", null))
                .thenReturn(new StatementImportResult(saved, dedup));

        String output = commands.parse(pdfFile, "bob-acc");

        verify(statementService).importStatement(pdfFile, FileType.PDF, StatementType.BOB_ACC, "bob-acc", null);
        verify(enrichmentService).enrichStatementAsync(12L);
        assertThat(output).contains("Parsed 1 transactions from bob.pdf (BOB_ACC).");
    }

    @Test
    @DisplayName("importStatement prompts and retries when PDF requires password and wrong password is entered first")
    void parse_whenPdfLocked_promptsAndRetriesUntilSuccess(@TempDir Path tempDir) throws Exception {
        File pdfFile = tempDir.resolve("locked.pdf").toFile();
        Files.write(pdfFile.toPath(), "%PDF-1.4\n...".getBytes());
        when(instrumentService.getStatementType("icici-cc")).thenReturn(Optional.of(StatementType.ICICI_CC));

        when(statementService.importStatement(pdfFile, FileType.PDF, StatementType.ICICI_CC, "icici-cc", null))
                .thenThrow(new PdfPasswordException("locked", false));
        when(statementService.importStatement(pdfFile, FileType.PDF, StatementType.ICICI_CC, "icici-cc", "wrong"))
                .thenThrow(new PdfPasswordException("wrong", true));

        NormalizedTransaction txn = NormalizedTransaction.builder()
                .datetime(LocalDateTime.of(2024, 4, 1, 0, 0))
                .amount(500.0)
                .direction(TxnDirection.DEBIT)
                .type(TxnType.PURCHASE)
                .mode(TxnMode.CREDIT_CARD)
                .counterparty("SWIGGY")
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();
        Statement saved = Statement.builder().id(11L).fileType(FileType.PDF).instrumentId("icici-cc").build();
        DeduplicationResult dedup = new DeduplicationResult(List.of(txn), List.of(), List.of(), null);
        when(statementService.importStatement(pdfFile, FileType.PDF, StatementType.ICICI_CC, "icici-cc", "secret"))
                .thenReturn(new StatementImportResult(saved, dedup));

        when(promptHelper.promptPassword(eq("PDF is password-protected. Enter PDF password (leave blank to cancel):"), any(), any(), any()))
                .thenReturn(Optional.of("wrong"));
        when(promptHelper.promptPassword(eq("Incorrect password. Enter PDF password (leave blank to cancel):"), any(), any(), any()))
                .thenReturn(Optional.of("secret"));

        String output = commands.parse(pdfFile, "icici-cc");

        verify(statementService).importStatement(pdfFile, FileType.PDF, StatementType.ICICI_CC, "icici-cc", "secret");
        assertThat(output).contains("Parsed 1 transactions from locked.pdf (ICICI_CC).");
    }

    @Test
    @DisplayName("importStatement cancels cleanly when user leaves PDF password prompt blank")
    void parse_whenPdfLockedAndPromptCancelled_returnsCancelledMessage(@TempDir Path tempDir) throws Exception {
        File pdfFile = tempDir.resolve("locked-cancel.pdf").toFile();
        Files.write(pdfFile.toPath(), "%PDF-1.4\n...".getBytes());
        when(instrumentService.getStatementType("icici-cc")).thenReturn(Optional.of(StatementType.ICICI_CC));

        when(statementService.importStatement(pdfFile, FileType.PDF, StatementType.ICICI_CC, "icici-cc", null))
                .thenThrow(new PdfPasswordException("locked", false));
        when(promptHelper.promptPassword(any(), any(), any(), any())).thenReturn(Optional.empty());

        String output = commands.parse(pdfFile, "icici-cc");

        assertThat(output).contains("Import cancelled").contains("locked-cancel.pdf");
    }

    @Test
    @DisplayName("importStatement stops after 3 failed PDF password attempts")
    void parse_whenPdfPasswordFailsThreeTimes_stopsAndReturnsError(@TempDir Path tempDir) throws Exception {
        File pdfFile = tempDir.resolve("locked-max.pdf").toFile();
        Files.write(pdfFile.toPath(), "%PDF-1.4\n...".getBytes());
        when(instrumentService.getStatementType("icici-cc")).thenReturn(Optional.of(StatementType.ICICI_CC));

        when(statementService.importStatement(pdfFile, FileType.PDF, StatementType.ICICI_CC, "icici-cc", null))
                .thenThrow(new PdfPasswordException("locked", false));
        when(statementService.importStatement(eq(pdfFile), eq(FileType.PDF), eq(StatementType.ICICI_CC), eq("icici-cc"), eq("bad1")))
                .thenThrow(new PdfPasswordException("wrong", true));
        when(statementService.importStatement(eq(pdfFile), eq(FileType.PDF), eq(StatementType.ICICI_CC), eq("icici-cc"), eq("bad2")))
                .thenThrow(new PdfPasswordException("wrong", true));
        when(statementService.importStatement(eq(pdfFile), eq(FileType.PDF), eq(StatementType.ICICI_CC), eq("icici-cc"), eq("bad3")))
                .thenThrow(new PdfPasswordException("wrong", true));

        when(promptHelper.promptPassword(eq("PDF is password-protected. Enter PDF password (leave blank to cancel):"), any(), any(), any()))
                .thenReturn(Optional.of("bad1"));
        when(promptHelper.promptPassword(eq("Incorrect password. Enter PDF password (leave blank to cancel):"), any(), any(), any()))
                .thenReturn(Optional.of("bad2"), Optional.of("bad3"));

        String output = commands.parse(pdfFile, "icici-cc");

        verify(promptHelper, org.mockito.Mockito.times(3)).promptPassword(any(), any(), any(), any());
        assertThat(output)
                .contains("Import failed:")
                .contains("Incorrect PDF password after 3 attempts")
                .contains("locked-max.pdf");
    }

    @Test
    @DisplayName("review treats non-purchase pre-typed transaction without category as pre-categorized")
    void review_whenNonPurchasePreTypedWithoutCategory_treatsAsPreCategorized() throws Exception {
        Long stmtId = 1L;
        Long txnId = 10L;
        NormalizedTransaction txn = NormalizedTransaction.builder()
                .id(txnId)
                .statementId(stmtId)
                .amount(5000.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.parse("2024-09-01T10:00:00"))
                .counterparty("SELF TRANSFER")
                .mode(TxnMode.UPI)
                .type(TxnType.SELF_ACCOUNT_TRANSFER)
                .category(null)
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        when(reviewService.findStatementOrDefaultToLatest(stmtId)).thenReturn(Optional.of(Statement.builder().id(stmtId).build()));
        when(reviewService.findPendingReviewTransaction(stmtId)).thenReturn(List.of(txn));
        when(reviewService.getTransaction(txnId)).thenReturn(Optional.of(txn));

        ByteArrayOutputStream out = mockTerminalInput("\r");

        commands.review(stmtId);

        verify(reviewService).resolveTransaction(txnId, TxnType.SELF_ACCOUNT_TRANSFER, null, null, null);
        String console = out.toString();
        assertThat(console)
                .contains("[1/1] ✅")
                .contains("SELF_ACCOUNT_TRANSFER")
                .doesNotContain("| null")
                .contains("[Enter] Confirm  [c] Change Category")
                .contains("✓ Resolved");
    }
}
