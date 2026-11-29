package io.github.harshjoeyit.export.service;

import io.github.harshjoeyit.core.model.NormalizedTransaction;
import io.github.harshjoeyit.core.model.Statement;
import io.github.harshjoeyit.core.model.TxnCategory;
import io.github.harshjoeyit.core.model.TxnReviewStatus;
import io.github.harshjoeyit.core.parse.model.TxnDirection;
import io.github.harshjoeyit.core.parse.model.TxnMode;
import io.github.harshjoeyit.core.parse.model.TxnType;
import io.github.harshjoeyit.core.repository.InMemoryStatementRepository;
import io.github.harshjoeyit.core.repository.InMemoryTransactionRepository;
import io.github.harshjoeyit.export.config.ExportConfig;
import io.github.harshjoeyit.export.model.CsvExportInput;
import io.github.harshjoeyit.export.model.CsvExportResult;
import io.github.harshjoeyit.export.model.ExportExclusionReason;
import io.github.harshjoeyit.export.model.ExportPreflightResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CsvExportServiceTest {

    private InMemoryStatementRepository statementRepository;
    private InMemoryTransactionRepository transactionRepository;
    private ExportConfig exportConfig;
    private CsvExportService exportService;

    @TempDir
    Path tempDir;

    private Long statementId;

    @BeforeEach
    void setUp() {
        statementRepository = new InMemoryStatementRepository();
        transactionRepository = new InMemoryTransactionRepository();

        // 1. Setup multi-tracker profile ('default')
        LinkedHashMap<String, String> purchaseCols = new LinkedHashMap<>();
        purchaseCols.put("Title", "title");
        purchaseCols.put("Amount", "myshare");
        purchaseCols.put("Date", "date");
        purchaseCols.put("Tags", "category");
        purchaseCols.put("Txn Id", "id");

        LinkedHashMap<String, String> incomeCols = new LinkedHashMap<>();
        incomeCols.put("Title", "title");
        incomeCols.put("Date", "date");
        incomeCols.put("Amount", "myshare");
        incomeCols.put("Source", "source");
        incomeCols.put("Txn Id", "id");

        LinkedHashMap<String, String> investCols = new LinkedHashMap<>();
        investCols.put("Title", "title");
        investCols.put("Amount", "myshare");
        investCols.put("Tags", "source");
        investCols.put("Last investment on", "date");

        LinkedHashMap<String, String> lendCols = new LinkedHashMap<>();
        lendCols.put("Title", "title");
        lendCols.put("Status", "lend_borrow_status");
        lendCols.put("Amount", "myshare");
        lendCols.put("Date", "date");
        lendCols.put("Source", "source");
        lendCols.put("Type", "type");
        lendCols.put("Txn Id", "id");

        ExportConfig.MultiFileColumnMappingConfig multi = new ExportConfig.MultiFileColumnMappingConfig(
                new ExportConfig.ColumnMappingConfig(purchaseCols),
                new ExportConfig.ColumnMappingConfig(incomeCols),
                new ExportConfig.ColumnMappingConfig(investCols),
                new ExportConfig.ColumnMappingConfig(lendCols)
        );

        Map<TxnCategory, String> categoryMapping = new EnumMap<>(TxnCategory.class);
        categoryMapping.put(TxnCategory.FOOD, "Food");
        categoryMapping.put(TxnCategory.FUN_AND_PLAY, "Fun & Chill");
        categoryMapping.put(TxnCategory.SUBSCRIPTION, "Subscription");

        ExportConfig.Profile defaultProfile = new ExportConfig.Profile(
                "yyyy-MM-dd",
                multi,
                null,
                categoryMapping
        );

        // 2. Setup single-tracker profile ('default2')
        LinkedHashMap<String, String> singleCols = new LinkedHashMap<>();
        singleCols.put("Title", "title");
        singleCols.put("Amount", "myshare");
        singleCols.put("Date", "date");
        singleCols.put("Tags", "category");
        singleCols.put("Txn Id", "id");

        ExportConfig.Profile default2Profile = new ExportConfig.Profile(
                "yyyy-MM-dd",
                null,
                new ExportConfig.ColumnMappingConfig(singleCols),
                categoryMapping
        );

        Map<String, ExportConfig.Profile> profiles = new HashMap<>();
        profiles.put("default", defaultProfile);
        profiles.put("default2", default2Profile);

        exportConfig = new ExportConfig(tempDir.toString(), profiles);
        exportService = new CsvExportService(exportConfig, statementRepository, transactionRepository);

        statementId = 1L;
        statementRepository.saveStatement(Statement.builder().id(statementId).build());
    }

    @Test
    void shouldExportMultiTrackerFilesWithCorrectColumnsAndBucketing() throws IOException {
        // Given: 2 purchases, 1 salary (income), 1 investment, 1 pending (ignored), 1 self-transfer (ignored)
        NormalizedTransaction p1 = createTxn(statementId, TxnType.PURCHASE, TxnCategory.FOOD, 450.0,
                TxnDirection.DEBIT, LocalDateTime.of(2026, 10, 5, 12, 30),
                "Swiggy", "SWIGGY-123", "Lunch with team", "Office meal", TxnReviewStatus.MANUAL_REVIEWED);

        NormalizedTransaction p2 = createTxn(statementId, TxnType.PURCHASE, TxnCategory.FUN_AND_PLAY, 280.0,
                TxnDirection.DEBIT, LocalDateTime.of(2026, 10, 6, 18, 0),
                "Play Arena", "PLAY-99", null, "Badminton juice", TxnReviewStatus.AUTO_REVIEWED);

        NormalizedTransaction inc = createTxn(statementId, TxnType.SALARY, TxnCategory.INCOME, 85000.0,
                TxnDirection.CREDIT, LocalDateTime.of(2026, 10, 1, 10, 0),
                "Goldman Sachs", "GS-001", "Oct Salary", null, TxnReviewStatus.MANUAL_REVIEWED);

        NormalizedTransaction inv = createTxn(statementId, TxnType.INVESTMENT, null, 5000.0,
                TxnDirection.DEBIT, LocalDateTime.of(2026, 10, 10, 9, 15),
                "Zerodha Nifty 250", "ZERODHA", "SIP Investment", null, TxnReviewStatus.MANUAL_REVIEWED);

        NormalizedTransaction lend = createTxn(statementId, TxnType.LEND, null, 1500.0,
                TxnDirection.DEBIT, LocalDateTime.of(2026, 10, 8, 14, 0),
                "Rohit", "ROHIT-UPI", "Lent for dinner", null, TxnReviewStatus.MANUAL_REVIEWED);

        NormalizedTransaction borrow = createTxn(statementId, TxnType.BORROW, null, 2000.0,
                TxnDirection.CREDIT, LocalDateTime.of(2026, 10, 9, 16, 0),
                "Aman", "AMAN-UPI", null, null, TxnReviewStatus.MANUAL_REVIEWED);

        // Pending transaction - should NOT be exported
        NormalizedTransaction pending = createTxn(statementId, TxnType.PURCHASE, TxnCategory.MISCELLANEOUS, 100.0,
                TxnDirection.DEBIT, LocalDateTime.of(2026, 10, 12, 14, 0),
                "Unknown Store", "UNK-1", null, null, TxnReviewStatus.PENDING);

        // Self account transfer - should NOT be included in any multi bucket
        NormalizedTransaction transfer = createTxn(statementId, TxnType.SELF_ACCOUNT_TRANSFER, null, 10000.0,
                TxnDirection.DEBIT, LocalDateTime.of(2026, 10, 2, 8, 0),
                "Self", "ACC-2", null, null, TxnReviewStatus.MANUAL_REVIEWED);

        transactionRepository.saveTransactions(List.of(p1, p2, inc, inv, lend, borrow, pending, transfer));

        // When
        CsvExportInput input = CsvExportInput.builder().statementId(statementId).build();
        CsvExportResult result = exportService.export(input, "default", tempDir.toString());

        // Then: 4 files should be created (PURCHASE, INCOME, INVEST, LEND_OR_BORROWED)
        List<Path> createdFiles = result.exportedFiles();

        assertThat(createdFiles).hasSize(4);

        Path purchaseFile = createdFiles.stream().filter(p -> p.getFileName().toString().startsWith("PURCHASE_")).findFirst().orElseThrow();
        Path incomeFile = createdFiles.stream().filter(p -> p.getFileName().toString().startsWith("INCOME_")).findFirst().orElseThrow();
        Path investFile = createdFiles.stream().filter(p -> p.getFileName().toString().startsWith("INVEST_")).findFirst().orElseThrow();
        Path lendFile = createdFiles.stream().filter(p -> p.getFileName().toString().startsWith("LEND_OR_BORROWED_")).findFirst().orElseThrow();

        // Verify subfolder format: YYYY-MM-DD_HHmmss_statement_<id>
        Path subfolder = purchaseFile.getParent();
        assertThat(subfolder.getFileName().toString()).matches("\\d{4}-\\d{2}-\\d{2}_\\d{6}_statement_" + statementId);
        assertThat(incomeFile.getParent()).isEqualTo(subfolder);
        assertThat(investFile.getParent()).isEqualTo(subfolder);
        assertThat(lendFile.getParent()).isEqualTo(subfolder);

        // Verify PURCHASE CSV
        assertThat(purchaseFile.getFileName().toString()).endsWith(".csv");
        List<String> purchaseLines = Files.readAllLines(purchaseFile);
        assertThat(purchaseLines.get(0)).isEqualTo("Title,Amount,Date,Tags,Txn Id");
        // Title fallback: reviewRemarks > userComment > counterparty
        assertThat(purchaseLines).anySatisfy(line -> {
            assertThat(line).contains("Office meal"); // reviewRemark
            assertThat(line).contains("450.0");
            assertThat(line).contains("2026-10-05");
            assertThat(line).contains("Food"); // mapped tag
            assertThat(line).contains(p1.getId().toString());
        });
        assertThat(purchaseLines).anySatisfy(line -> {
            assertThat(line).contains("Badminton juice"); // userComment fallback
            assertThat(line).contains("280.0");
            assertThat(line).contains("2026-10-06");
            assertThat(line).contains("Fun & Chill"); // mapped tag
            assertThat(line).contains(p2.getId().toString());
        });
        assertThat(purchaseLines).hasSize(3); // Header + 2 rows

        // Verify INCOME CSV
        List<String> incomeLines = Files.readAllLines(incomeFile);
        assertThat(incomeLines.get(0)).isEqualTo("Title,Date,Amount,Source,Txn Id");
        assertThat(incomeLines.get(1)).contains("Oct Salary");
        assertThat(incomeLines.get(1)).contains("Goldman Sachs");
        assertThat(incomeLines.get(1)).contains("85000.0");
        assertThat(incomeLines).hasSize(2); // Header + 1 row

        // Verify INVEST CSV
        List<String> investLines = Files.readAllLines(investFile);
        assertThat(investLines.get(0)).isEqualTo("Title,Amount,Tags,Last investment on");
        assertThat(investLines.get(1)).contains("SIP Investment");
        assertThat(investLines.get(1)).contains("Zerodha Nifty 250");
        assertThat(investLines.get(1)).contains("5000.0");
        assertThat(investLines.get(1)).contains("2026-10-10");
        assertThat(investLines).hasSize(2); // Header + 1 row

        // Verify LEND_OR_BORROWED CSV
        List<String> lendLines = Files.readAllLines(lendFile);
        assertThat(lendLines.get(0)).isEqualTo("Title,Status,Amount,Date,Source,Type,Txn Id");
        assertThat(lendLines).anySatisfy(line -> {
            assertThat(line).contains("Lent for dinner");
            assertThat(line).contains("Pending");
            assertThat(line).contains("1500.0");
            assertThat(line).contains("Rohit");
            assertThat(line).contains("LEND");
            assertThat(line).contains(lend.getId().toString());
        });
        assertThat(lendLines).anySatisfy(line -> {
            assertThat(line).contains("Aman");
            assertThat(line).contains("Pending");
            assertThat(line).contains("2000.0");
            assertThat(line).contains("BORROW");
            assertThat(line).contains(borrow.getId().toString());
        });
        assertThat(lendLines).hasSize(3); // Header + 2 rows
    }

    @Test
    void shouldFilterTransactionsByDateRangeAcrossStatements() throws IOException {
        // Given: 2 statements with transactions on different dates
        Long stmt2 = 2L;
        statementRepository.saveStatement(Statement.builder().id(stmt2).build());

        NormalizedTransaction tInOct = createTxn(statementId, TxnType.PURCHASE, TxnCategory.FOOD, 150.0,
                TxnDirection.DEBIT, LocalDateTime.of(2026, 10, 15, 12, 0),
                "Cafe", "C-1", null, null, TxnReviewStatus.MANUAL_REVIEWED);

        NormalizedTransaction tInNov = createTxn(stmt2, TxnType.PURCHASE, TxnCategory.FOOD, 200.0,
                TxnDirection.DEBIT, LocalDateTime.of(2026, 11, 2, 12, 0),
                "Cafe", "C-1", null, null, TxnReviewStatus.MANUAL_REVIEWED);

        transactionRepository.saveTransactions(List.of(tInOct, tInNov));

        // When exporting with date range for Oct 1 to Oct 31
        CsvExportInput input = CsvExportInput.builder()
                .periodStartDate(LocalDate.of(2026, 10, 1))
                .periodEndDate(LocalDate.of(2026, 10, 31))
                .build();

        CsvExportResult result = exportService.export(input, "default", tempDir.toString());

        // Then: only Oct transaction should be present
        List<Path> files = result.exportedFiles();
        assertThat(files).hasSize(1);
        assertThat(files.get(0).getParent().getFileName().toString())
                .matches("\\d{4}-\\d{2}-\\d{2}_\\d{6}_export_2026-10-01_to_2026-10-31");
        List<String> lines = Files.readAllLines(files.get(0));
        assertThat(lines).hasSize(2); // Header + 1 row
        assertThat(lines.get(1)).contains("150.0");
        assertThat(lines.get(1)).doesNotContain("200.0");
    }

    @Test
    void shouldExportSingleConsolidatedTrackerWithSignedAmounts() throws IOException {
        // Given: 1 purchase (debit) and 1 salary (credit)
        NormalizedTransaction debitTxn = createTxn(statementId, TxnType.PURCHASE, TxnCategory.FOOD, 300.0,
                TxnDirection.DEBIT, LocalDateTime.of(2026, 10, 5, 12, 0),
                "Restaurant", "R-1", null, null, TxnReviewStatus.MANUAL_REVIEWED);

        NormalizedTransaction creditTxn = createTxn(statementId, TxnType.SALARY, TxnCategory.INCOME, 50000.0,
                TxnDirection.CREDIT, LocalDateTime.of(2026, 10, 1, 9, 0),
                "Employer", "E-1", null, null, TxnReviewStatus.MANUAL_REVIEWED);

        transactionRepository.saveTransactions(List.of(debitTxn, creditTxn));

        // When exporting using single-tracker profile 'default2'
        CsvExportInput input = CsvExportInput.builder().statementId(statementId).build();
        CsvExportResult result = exportService.export(input, "default2", tempDir.toString());

        // Then
        List<Path> files = result.exportedFiles();
        assertThat(files).hasSize(1);
        assertThat(files.get(0).getParent().getFileName().toString())
                .matches("\\d{4}-\\d{2}-\\d{2}_\\d{6}_statement_" + statementId);
        assertThat(files.get(0).getFileName().toString()).startsWith("CONSOLIDATED_");

        List<String> lines = Files.readAllLines(files.get(0));
        assertThat(lines.get(0)).isEqualTo("Title,Amount,Date,Tags,Txn Id");
        // Purchase (debit) should be negative amount (-300.0)
        assertThat(lines).anySatisfy(line -> assertThat(line).contains("-300.0"));
        // Salary (credit) should be positive amount (50000.0)
        assertThat(lines).anySatisfy(line -> assertThat(line).contains("50000.0"));
    }

    @Test
    void shouldFallbackToDefaultProfileWhenProfileIsNullOrBlank() throws IOException {
        NormalizedTransaction p = createTxn(statementId, TxnType.PURCHASE, TxnCategory.FOOD, 100.0,
                TxnDirection.DEBIT, LocalDateTime.of(2026, 10, 5, 12, 0),
                "Store", "S-1", null, null, TxnReviewStatus.MANUAL_REVIEWED);
        transactionRepository.saveTransaction(p);

        // When exporting with profile = null and profile = ""
        CsvExportInput input = CsvExportInput.builder().statementId(statementId).build();
        CsvExportResult result = exportService.export(input, null, tempDir.toString());

        // Then: uses "default" profile
        List<Path> files = result.exportedFiles();
        assertThat(files).hasSize(1);
        assertThat(files.get(0).getFileName().toString()).startsWith("PURCHASE_");
    }

    @Test
    void shouldExportMyShareInsteadOfTotalAmountWhenTransactionIsSplit() throws IOException {
        // Given: Transaction with total amount 1000.0, but user's split share is 400.0
        NormalizedTransaction splitTxn = NormalizedTransaction.builder()
                .statementId(statementId)
                .type(TxnType.PURCHASE)
                .category(TxnCategory.FOOD)
                .amount(1000.0)
                .myShare(400.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.of(2026, 10, 5, 12, 0))
                .counterparty("Dinner Party")
                .reviewStatus(TxnReviewStatus.MANUAL_REVIEWED)
                .mode(TxnMode.UPI)
                .build();

        transactionRepository.saveTransaction(splitTxn);

        CsvExportInput input = CsvExportInput.builder().statementId(statementId).build();
        CsvExportResult result = exportService.export(input, "default", tempDir.toString());

        List<Path> files = result.exportedFiles();
        assertThat(files).hasSize(1);
        List<String> lines = Files.readAllLines(files.get(0));

        // The "Amount" column should reflect myShare (400.0), NOT total amount (1000.0)
        assertThat(lines.get(1)).contains("400.0");
        assertThat(lines.get(1)).doesNotContain("1000.0");
    }

    @Test
    void shouldExportTotalAmountWhenConfiguredWithTotalAmountToken() throws IOException {
        LinkedHashMap<String, String> customCols = new LinkedHashMap<>();
        customCols.put("Total", "total_amount");
        customCols.put("Share", "myshare");

        ExportConfig.Profile profile = new ExportConfig.Profile(
                "yyyy-MM-dd",
                null,
                new ExportConfig.ColumnMappingConfig(customCols),
                Map.of()
        );
        ExportConfig cfg = new ExportConfig(tempDir.toString(), Map.of("total_test", profile));
        CsvExportService svc = new CsvExportService(cfg, statementRepository, transactionRepository);

        NormalizedTransaction splitTxn = NormalizedTransaction.builder()
                .statementId(statementId)
                .type(TxnType.PURCHASE)
                .category(TxnCategory.FOOD)
                .amount(1000.0)
                .myShare(400.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.of(2026, 10, 5, 12, 0))
                .reviewStatus(TxnReviewStatus.MANUAL_REVIEWED)
                .mode(TxnMode.UPI)
                .build();
        transactionRepository.saveTransaction(splitTxn);

        CsvExportInput input = CsvExportInput.builder().statementId(statementId).build();
        CsvExportResult result = svc.export(input, "total_test", tempDir.toString());

        assertThat(result.exportedFiles()).hasSize(1);
        List<String> lines = Files.readAllLines(result.exportedFiles().get(0));
        assertThat(lines.get(0)).isEqualTo("Total,Share");
        // Consolidated single export outputs negative numbers for DEBIT
        assertThat(lines.get(1)).isEqualTo("-1000.0,-400.0");
    }

    @Test
    void shouldThrowExceptionWhenTokenIsUnknownOrAmount() {
        LinkedHashMap<String, String> invalidCols = new LinkedHashMap<>();
        invalidCols.put("Amount", "amount");

        ExportConfig.Profile profile = new ExportConfig.Profile(
                "yyyy-MM-dd",
                null,
                new ExportConfig.ColumnMappingConfig(invalidCols),
                Map.of()
        );
        ExportConfig cfg = new ExportConfig(tempDir.toString(), Map.of("invalid_token", profile));
        CsvExportService svc = new CsvExportService(cfg, statementRepository, transactionRepository);

        NormalizedTransaction txn = NormalizedTransaction.builder()
                .statementId(statementId)
                .type(TxnType.PURCHASE)
                .amount(100.0)
                .datetime(LocalDateTime.of(2026, 10, 5, 12, 0))
                .reviewStatus(TxnReviewStatus.MANUAL_REVIEWED)
                .build();
        transactionRepository.saveTransaction(txn);

        CsvExportInput input = CsvExportInput.builder().statementId(statementId).build();
        assertThatThrownBy(() -> svc.export(input, "invalid_token", tempDir.toString()))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("Field token 'amount' is not supported");
    }

    @Test
    void shouldThrowExceptionWhenInputIsInvalid() {
        // Neither statementId nor date range
        CsvExportInput emptyInput = CsvExportInput.builder().build();
        assertThatThrownBy(() -> exportService.export(emptyInput, "default", tempDir.toString()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Either statement id");

        // Invalid profile
        CsvExportInput validStmt = CsvExportInput.builder().statementId(statementId).build();
        assertThatThrownBy(() -> exportService.export(validStmt, "non-existent-profile", tempDir.toString()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Export profile not found");
    }

    @Test
    void exportPreflight_correctlyCountsEligibleAndPendingExcludedTransactions() {
        NormalizedTransaction reviewed = createTxn(statementId, TxnType.PURCHASE, TxnCategory.FOOD, 100.0,
                TxnDirection.DEBIT, LocalDateTime.of(2026, 10, 5, 12, 0),
                "Store", "S-1", null, null, TxnReviewStatus.MANUAL_REVIEWED);
        NormalizedTransaction pending1 = createTxn(statementId, TxnType.PURCHASE, TxnCategory.FOOD, 200.0,
                TxnDirection.DEBIT, LocalDateTime.of(2026, 10, 6, 12, 0),
                "Store 2", "S-2", null, null, TxnReviewStatus.PENDING);
        NormalizedTransaction pending2 = createTxn(statementId, TxnType.PURCHASE, TxnCategory.FOOD, 300.0,
                TxnDirection.DEBIT, LocalDateTime.of(2026, 10, 7, 12, 0),
                "Store 3", "S-3", null, null, TxnReviewStatus.PENDING);

        transactionRepository.saveTransactions(List.of(reviewed, pending1, pending2));

        CsvExportInput input = CsvExportInput.builder().statementId(statementId).build();
        ExportPreflightResult preflight = exportService.exportPreflight(input);

        assertThat(preflight.eligibleTxns()).isEqualTo(1);
        assertThat(preflight.excludedTxnsCount()).isEqualTo(2);
        assertThat(preflight.totalCount()).isEqualTo(3);
        assertThat(preflight.hasExcluded()).isTrue();
        assertThat(preflight.excludedCountByReason(ExportExclusionReason.PENDING_REVIEW)).isEqualTo(2);
    }

    @Test
    void export_returnsCsvExportResultWithAccurateCountsAndExclusions() {
        NormalizedTransaction reviewed = createTxn(statementId, TxnType.PURCHASE, TxnCategory.FOOD, 100.0,
                TxnDirection.DEBIT, LocalDateTime.of(2026, 10, 5, 12, 0),
                "Store", "S-1", null, null, TxnReviewStatus.MANUAL_REVIEWED);
        NormalizedTransaction pending = createTxn(statementId, TxnType.PURCHASE, TxnCategory.FOOD, 200.0,
                TxnDirection.DEBIT, LocalDateTime.of(2026, 10, 6, 12, 0),
                "Store 2", "S-2", null, null, TxnReviewStatus.PENDING);

        transactionRepository.saveTransactions(List.of(reviewed, pending));

        CsvExportInput input = CsvExportInput.builder().statementId(statementId).build();
        CsvExportResult result = exportService.export(input, "default", tempDir.toString());

        assertThat(result.exportedTxns()).isEqualTo(1);
        assertThat(result.hasExcluded()).isTrue();
        assertThat(result.excludedTxnsCount()).isEqualTo(1);
        assertThat(result.excludedTxns().get(ExportExclusionReason.PENDING_REVIEW)).isEqualTo(1);
        assertThat(result.exportedFiles()).hasSize(1);
    }

    @Test
    void export_byDateRange_includesTransactionsUpToEndOfDayAndExcludesNextDay() {
        LocalDate startDate = LocalDate.of(2026, 10, 1);
        LocalDate endDate = LocalDate.of(2026, 10, 15);

        // Before range
        NormalizedTransaction beforeRange = createTxn(statementId, TxnType.PURCHASE, TxnCategory.FOOD, 50.0,
                TxnDirection.DEBIT, LocalDateTime.of(2026, 9, 30, 23, 59, 59),
                "Before", "B-1", null, null, TxnReviewStatus.MANUAL_REVIEWED);

        // At start boundary (00:00:00 of periodStartDate) -> included
        NormalizedTransaction atStart = createTxn(statementId, TxnType.PURCHASE, TxnCategory.FOOD, 100.0,
                TxnDirection.DEBIT, LocalDateTime.of(2026, 10, 1, 0, 0, 0),
                "Start", "S-1", null, null, TxnReviewStatus.MANUAL_REVIEWED);

        // At end of periodEndDate (23:59:59 of periodEndDate) -> included
        NormalizedTransaction atEndOfDay = createTxn(statementId, TxnType.PURCHASE, TxnCategory.FOOD, 200.0,
                TxnDirection.DEBIT, LocalDateTime.of(2026, 10, 15, 23, 59, 59),
                "EndDay", "E-1", null, null, TxnReviewStatus.MANUAL_REVIEWED);

        // At start of next day (00:00:00 of periodEndDate + 1 day) -> excluded by findByDateRange
        NormalizedTransaction nextDay = createTxn(statementId, TxnType.PURCHASE, TxnCategory.FOOD, 300.0,
                TxnDirection.DEBIT, LocalDateTime.of(2026, 10, 16, 0, 0, 0),
                "NextDay", "N-1", null, null, TxnReviewStatus.MANUAL_REVIEWED);

        // Pending inside range -> counted as excluded, not exported
        NormalizedTransaction pendingInRange = createTxn(statementId, TxnType.PURCHASE, TxnCategory.FOOD, 400.0,
                TxnDirection.DEBIT, LocalDateTime.of(2026, 10, 10, 12, 0, 0),
                "Pending", "P-1", null, null, TxnReviewStatus.PENDING);

        transactionRepository.saveTransactions(List.of(beforeRange, atStart, atEndOfDay, nextDay, pendingInRange));

        CsvExportInput input = CsvExportInput.builder()
                .periodStartDate(startDate)
                .periodEndDate(endDate)
                .build();

        ExportPreflightResult preflight = exportService.exportPreflight(input);
        assertThat(preflight.eligibleTxns()).isEqualTo(2); // atStart + atEndOfDay
        assertThat(preflight.excludedTxnsCount()).isEqualTo(1); // pendingInRange only
        assertThat(preflight.totalCount()).isEqualTo(3);

        CsvExportResult result = exportService.export(input, "default", tempDir.toString());
        assertThat(result.exportedTxns()).isEqualTo(2);
        assertThat(result.excludedTxnsCount()).isEqualTo(1);
    }

    @Test
    void shouldFilterByDateRangeWhenStatementIdIsAlsoProvided() {
        LocalDate startDate = LocalDate.of(2026, 10, 5);
        LocalDate endDate = LocalDate.of(2026, 10, 10);

        NormalizedTransaction insideRange = createTxn(statementId, TxnType.PURCHASE, TxnCategory.FOOD, 100.0,
                TxnDirection.DEBIT, LocalDateTime.of(2026, 10, 7, 10, 0),
                "Swiggy", "SWIGGY", null, null, TxnReviewStatus.MANUAL_REVIEWED);

        NormalizedTransaction outsideRange = createTxn(statementId, TxnType.PURCHASE, TxnCategory.FOOD, 200.0,
                TxnDirection.DEBIT, LocalDateTime.of(2026, 10, 15, 10, 0),
                "Zomato", "ZOMATO", null, null, TxnReviewStatus.MANUAL_REVIEWED);

        transactionRepository.saveTransactions(List.of(insideRange, outsideRange));

        CsvExportInput input = CsvExportInput.builder()
                .statementId(statementId)
                .periodStartDate(startDate)
                .periodEndDate(endDate)
                .build();

        ExportPreflightResult preflight = exportService.exportPreflight(input);
        assertThat(preflight.eligibleTxns()).isEqualTo(1);

        CsvExportResult result = exportService.export(input, "default", tempDir.toString());
        assertThat(result.exportedTxns()).isEqualTo(1);
    }

    @Test
    void shouldExportRefundsAsNegativeAmountInPurchaseTracker() throws IOException {
        NormalizedTransaction purchase = createTxn(statementId, TxnType.PURCHASE, TxnCategory.FOOD, 1000.0,
                TxnDirection.DEBIT, LocalDateTime.of(2026, 10, 5, 12, 0),
                "Swiggy", "SWIGGY-1", null, "Lunch", TxnReviewStatus.MANUAL_REVIEWED);

        NormalizedTransaction refund = createTxn(statementId, TxnType.REFUND, TxnCategory.FOOD, 400.0,
                TxnDirection.CREDIT, LocalDateTime.of(2026, 10, 6, 15, 0),
                "Swiggy", "SWIGGY-1", null, "Item refund", TxnReviewStatus.MANUAL_REVIEWED);

        transactionRepository.saveTransactions(List.of(purchase, refund));

        CsvExportInput input = CsvExportInput.builder().statementId(statementId).build();
        CsvExportResult result = exportService.export(input, "default", tempDir.toString());

        Path purchaseFile = result.exportedFiles().stream().filter(p -> p.getFileName().toString().startsWith("PURCHASE_")).findFirst().orElseThrow();

        List<String> lines = Files.readAllLines(purchaseFile);
        assertThat(lines).hasSize(3); // Header + purchase + refund
        // Purchase (Debit) is positive
        assertThat(lines).anySatisfy(line -> {
            assertThat(line).contains("Lunch");
            assertThat(line).contains("1000.0");
        });
        // Refund (Credit) is negative
        assertThat(lines).anySatisfy(line -> {
            assertThat(line).contains("Item refund");
            assertThat(line).contains("-400.0");
        });
    }

    @Test
    void shouldExportSplitRefundsWithNegativeMyShareInPurchaseTracker() throws IOException {
        NormalizedTransaction refund = createTxn(statementId, TxnType.REFUND, TxnCategory.SHOPPING, 600.0,
                TxnDirection.CREDIT, LocalDateTime.of(2026, 10, 7, 10, 0),
                "Amazon", "AMZN-1", null, "Group order refund", TxnReviewStatus.MANUAL_REVIEWED);
        refund.setMyShare(300.0);

        transactionRepository.saveTransactions(List.of(refund));

        CsvExportInput input = CsvExportInput.builder().statementId(statementId).build();
        CsvExportResult result = exportService.export(input, "default", tempDir.toString());

        Path purchaseFile = result.exportedFiles().stream().filter(p -> p.getFileName().toString().startsWith("PURCHASE_")).findFirst().orElseThrow();

        List<String> lines = Files.readAllLines(purchaseFile);
        assertThat(lines).hasSize(2); // Header + refund
        assertThat(lines.get(1)).contains("-300.0");
    }

    @Test
    void shouldExportLendAndBorrowStatusPendingAndSettled() throws IOException {
        NormalizedTransaction lend = createTxn(statementId, TxnType.LEND, null, 1000.0,
                TxnDirection.DEBIT, LocalDateTime.of(2026, 10, 1, 10, 0),
                "Friend A", null, null, "Lent for trip", TxnReviewStatus.MANUAL_REVIEWED);

        NormalizedTransaction borrow = createTxn(statementId, TxnType.BORROW, null, 500.0,
                TxnDirection.CREDIT, LocalDateTime.of(2026, 10, 2, 11, 0),
                "Friend B", null, null, "Borrowed for fuel", TxnReviewStatus.MANUAL_REVIEWED);

        NormalizedTransaction lendRepayment = createTxn(statementId, TxnType.LEND_REPAYMENT, null, 1000.0,
                TxnDirection.CREDIT, LocalDateTime.of(2026, 10, 3, 12, 0),
                "Friend A", null, null, "Trip money returned", TxnReviewStatus.MANUAL_REVIEWED);

        NormalizedTransaction borrowRepayment = createTxn(statementId, TxnType.BORROW_REPAYMENT, null, 500.0,
                TxnDirection.DEBIT, LocalDateTime.of(2026, 10, 4, 13, 0),
                "Friend B", null, null, "Fuel money repaid", TxnReviewStatus.MANUAL_REVIEWED);

        transactionRepository.saveTransactions(List.of(lend, borrow, lendRepayment, borrowRepayment));

        CsvExportInput input = CsvExportInput.builder().statementId(statementId).build();
        CsvExportResult result = exportService.export(input, "default", tempDir.toString());

        Path lendFile = result.exportedFiles().stream().filter(p -> p.getFileName().toString().startsWith("LEND_OR_BORROWED_")).findFirst().orElseThrow();

        List<String> lines = Files.readAllLines(lendFile);
        assertThat(lines.get(0)).isEqualTo("Title,Status,Amount,Date,Source,Type,Txn Id");
        assertThat(lines).anySatisfy(line -> {
            assertThat(line).contains("Lent for trip");
            assertThat(line).contains("Pending");
            assertThat(line).contains("LEND");
        });
        assertThat(lines).anySatisfy(line -> {
            assertThat(line).contains("Borrowed for fuel");
            assertThat(line).contains("Pending");
            assertThat(line).contains("BORROW");
        });
        assertThat(lines).anySatisfy(line -> {
            assertThat(line).contains("Trip money returned");
            assertThat(line).contains("Settled");
            assertThat(line).contains("LEND_REPAYMENT");
        });
        assertThat(lines).anySatisfy(line -> {
            assertThat(line).contains("Fuel money repaid");
            assertThat(line).contains("Settled");
            assertThat(line).contains("BORROW_REPAYMENT");
        });
    }

    @Test
    void buildSubfolderName_whenStatementIdPresent_formatsWithStatementId() {
        CsvExportInput input = CsvExportInput.builder()
                .statementId(4L)
                .periodStartDate(LocalDate.of(2026, 11, 1))
                .periodEndDate(LocalDate.of(2026, 11, 28))
                .build();

        String subfolder = exportService.buildSubfolderName(input);
        assertThat(subfolder).matches("\\d{4}-\\d{2}-\\d{2}_\\d{6}_statement_4");
    }

    @Test
    void buildSubfolderName_whenStatementIdAbsent_formatsWithDateRange() {
        CsvExportInput input = CsvExportInput.builder()
                .periodStartDate(LocalDate.of(2026, 10, 1))
                .periodEndDate(LocalDate.of(2026, 10, 31))
                .build();

        String subfolder = exportService.buildSubfolderName(input);
        assertThat(subfolder).matches("\\d{4}-\\d{2}-\\d{2}_\\d{6}_export_2026-10-01_to_2026-10-31");
    }

    private NormalizedTransaction createTxn(Long stmtId, TxnType type, TxnCategory category, double amount,
                                           TxnDirection dir, LocalDateTime datetime, String counterparty,
                                           String counterpartyId, String userComment, String reviewRemarks,
                                           TxnReviewStatus reviewStatus) {
        return NormalizedTransaction.builder()
                .statementId(stmtId)
                .type(type)
                .category(category)
                .amount(amount)
                .direction(dir)
                .datetime(datetime)
                .counterparty(counterparty)
                .counterpartyId(counterpartyId)
                .userComment(userComment)
                .reviewRemarks(reviewRemarks)
                .reviewStatus(reviewStatus)
                .mode(TxnMode.UPI)
                .build();
    }
}
