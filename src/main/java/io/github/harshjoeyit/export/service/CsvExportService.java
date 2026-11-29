package io.github.harshjoeyit.export.service;

import io.github.harshjoeyit.core.model.NormalizedTransaction;
import io.github.harshjoeyit.core.model.TxnCategory;
import io.github.harshjoeyit.core.model.TxnReviewStatus;
import io.github.harshjoeyit.core.parse.model.TxnDirection;
import io.github.harshjoeyit.core.repository.StatementRepository;
import io.github.harshjoeyit.core.repository.TransactionRepository;
import io.github.harshjoeyit.export.config.ExportConfig;
import io.github.harshjoeyit.export.model.*;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.springframework.stereotype.Service;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

import static java.lang.String.join;

/**
 * Fetches transactions for a statement from TransactionRepository.
 * The Config: Uses the profile from ExportConfig.
 * The Formatting: Formats cells (dates, amounts, category tags, title fallbacks).
 * The Writer: Uses Apache Commons CSV (CSVPrinter) to write files into the target output directory.
 */
@Slf4j
@Service
public class CsvExportService {
    private final ExportConfig exportConfig;
    private final StatementRepository statementRepository;
    private final TransactionRepository transactionRepository;

    private static final String DEFAULT_EXPORT_DIR = "./export";
    private static final String DEFAULT_DATE_FORMAT = "dd/MM/yy";

    // needs default profile in export-profile
    private static final String DEFAULT_PROFILE = "default";

    public CsvExportService(ExportConfig exportConfig,
                            StatementRepository statementRepository,
                            TransactionRepository transactionRepository
    ) {
        this.exportConfig = exportConfig;
        this.statementRepository = statementRepository;
        this.transactionRepository = transactionRepository;
    }

    public ExportPreflightResult exportPreflight(CsvExportInput csvExportInput) {
        if (csvExportInput.statementId() == null
                && (csvExportInput.periodStartDate() == null || csvExportInput.periodEndDate() == null)) {
            throw new IllegalArgumentException("Either statement id or period start and end date required for export");
        }

        // find transactions
        List<NormalizedTransaction> transactions = findTransactions(csvExportInput);
        // apply filters
        ExclusionResult exclusionResult = groupExcludedTransactions(transactions);

        return new ExportPreflightResult(exclusionResult.eligibleTxns().size(), exclusionResult.excludedTxns());
    }

    public CsvExportResult export(CsvExportInput csvExportInput, String profile, String outputDir) {
        if (csvExportInput.statementId() == null
                && (csvExportInput.periodStartDate() == null || csvExportInput.periodEndDate() == null)) {
            throw new IllegalArgumentException("Either statement id or period start and end date required for export");
        }

        String profileToUse = profile != null && !profile.isBlank() ? profile : DEFAULT_PROFILE;
        if (profileToUse.equals(DEFAULT_PROFILE)) {
            log.warn("Using {} profile", DEFAULT_PROFILE);
        }

        // Retrieve profile
        ExportConfig.Profile exportProfile = exportConfig.profiles() != null
                ? exportConfig.profiles().get(profileToUse)
                : null;
        if (exportProfile == null) {
            throw new IllegalArgumentException("Export profile not found: " + profileToUse);
        }
        DateTimeFormatter dateTimeFormatter = exportProfile.dateFormat() != null
                && !exportProfile.dateFormat().isBlank()
                ? DateTimeFormatter.ofPattern(exportProfile.dateFormat())
                : DateTimeFormatter.ofPattern(DEFAULT_DATE_FORMAT);

        // Fetch candidate transactions and filter
        List<NormalizedTransaction> candidateTransactions = findTransactions(csvExportInput);
        ExclusionResult exclusionResult = groupExcludedTransactions(candidateTransactions);
        List<NormalizedTransaction> eligibleTransactions = exclusionResult.eligibleTxns();

        String outputDirToUse = outputDir != null && !outputDir.isBlank() ? outputDir : DEFAULT_EXPORT_DIR;
        String subfolderName = buildSubfolderName(csvExportInput);
        Path exportSubfolder = Path.of(outputDirToUse, subfolderName);
        String targetDir = exportSubfolder.toString();
        List<Path> exportedFiles = new ArrayList<>();

        if (exportProfile.isMulti()) {
            Path purchase = writeFile(targetDir, ExportType.PURCHASE,
                    exportProfile.multi().purchase(),
                    filterByExportType(eligibleTransactions, ExportType.PURCHASE), exportProfile.categoryMapping(),
                    dateTimeFormatter);
            if (purchase != null) exportedFiles.add(purchase);

            Path income = writeFile(targetDir, ExportType.INCOME,
                    exportProfile.multi().income(),
                    filterByExportType(eligibleTransactions, ExportType.INCOME), exportProfile.categoryMapping(),
                    dateTimeFormatter);
            if (income != null) exportedFiles.add(income);

            Path invest = writeFile(targetDir, ExportType.INVEST,
                    exportProfile.multi().investment(),
                    filterByExportType(eligibleTransactions, ExportType.INVEST), exportProfile.categoryMapping(),
                    dateTimeFormatter);
            if (invest != null) exportedFiles.add(invest);

            if (exportProfile.multi().lendOrBorrowed() != null) {
                Path lend = writeFile(targetDir, ExportType.LEND_OR_BORROWED,
                        exportProfile.multi().lendOrBorrowed(),
                        filterByExportType(eligibleTransactions, ExportType.LEND_OR_BORROWED), exportProfile.categoryMapping(),
                        dateTimeFormatter);
                if (lend != null) exportedFiles.add(lend);
            }
        } else {
            Path single = writeFile(targetDir, ExportType.CONSOLIDATED,
                    exportProfile.single(),
                    eligibleTransactions, exportProfile.categoryMapping(),
                    dateTimeFormatter);
            if (single != null) exportedFiles.add(single);
        }

        int exportedTxnsCount = exportedFiles.isEmpty() ? 0 : eligibleTransactions.size();
        return new CsvExportResult(exportedTxnsCount, exclusionResult.excludedTxns(), exportedFiles);
    }

    String buildSubfolderName(CsvExportInput csvExportInput) {
        String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss"));
        if (csvExportInput.statementId() != null) {
            return String.format("%s_statement_%s", timestamp, csvExportInput.statementId());
        }
        return String.format("%s_export_%s_to_%s", timestamp, csvExportInput.periodStartDate(), csvExportInput.periodEndDate());
    }

    // Find the transactions per provided export input
    private List<NormalizedTransaction> findTransactions(CsvExportInput csvExportInput) {
        boolean hasDates = csvExportInput.periodStartDate() != null && csvExportInput.periodEndDate() != null;
        LocalDateTime start = hasDates ? csvExportInput.periodStartDate().atStartOfDay() : null;
        LocalDateTime end = hasDates ? csvExportInput.periodEndDate().plusDays(1).atStartOfDay() : null; // periodEndDate is exclusive

        if (csvExportInput.statementId() != null && hasDates) {
            return transactionRepository.findByStatementIdAndDateRange(csvExportInput.statementId(), start, end);
        }
        if (csvExportInput.statementId() != null) {
            return transactionRepository.findByStatementId(csvExportInput.statementId());
        }
        if (hasDates) {
            return transactionRepository.findByDateRange(start, end);
        }

        log.warn("No transactions found with given export input: {}", csvExportInput);
        return List.of();
    }

    // Filter and return transactions based on export type
    private List<NormalizedTransaction> filterByExportType(
            List <NormalizedTransaction> transactions, ExportType exportType) {
        return transactions
                .stream()
                .filter(txn -> exportType.getTxnTypes().contains(txn.getType()))
                .toList();
    }

    private record ExclusionResult (
            List<NormalizedTransaction> eligibleTxns,
            Map<ExportExclusionReason, Integer> excludedTxns
    ) { }

    private ExclusionResult groupExcludedTransactions(List<NormalizedTransaction> transactions) {
        List<NormalizedTransaction> eligibleTxns = new ArrayList<>();
        Map<ExportExclusionReason, Integer> excludedTxns = new HashMap<>();
        for (NormalizedTransaction txn : transactions) {
            if (txn.getReviewStatus() == null || txn.getReviewStatus() == TxnReviewStatus.PENDING) {
                excludedTxns.merge(ExportExclusionReason.PENDING_REVIEW, 1, Integer::sum);
            } else {
                eligibleTxns.add(txn);
            }
        }
        return new ExclusionResult(eligibleTxns, excludedTxns);
    }

    // Write to the export file
    private Path writeFile(String outputDir, ExportType exportType, ExportConfig.ColumnMappingConfig columnMappingConfig,
                           List<NormalizedTransaction> transactions, Map<TxnCategory, String> categoryMapping,
                           DateTimeFormatter dateTimeFormatter) {

        if (transactions.isEmpty()) {
            log.warn("No {} transactions found", exportType);
            return null;
        }

        Path outputFilePath = createFile(exportType.toString(), outputDir);
        String []header = columnMappingConfig.columns().keySet().toArray(new String[0]);

        // Configure the CSV format and define column headers
        CSVFormat csvFormat = CSVFormat.DEFAULT.builder()
                .setHeader(header)
                .get();

        // Open BufferedWriter and CSVPrinter
        try (
                BufferedWriter writer = Files.newBufferedWriter(outputFilePath);
                CSVPrinter csvPrinter = new CSVPrinter(writer, csvFormat)
        ) {
            for (NormalizedTransaction txn : transactions) {
                List<String> row = new ArrayList<>();

                for (String token : columnMappingConfig.columns().values()) {
                    row.add(getTransactionDataByToken(token, txn, categoryMapping, exportType, dateTimeFormatter));
                }
                // Write the row
                csvPrinter.printRecord(row);
            }

            log.info("CSV file saved successfully at: {}", outputFilePath);
            return outputFilePath;
        } catch (IOException e) {
            log.error("Failed to write to csv file: {}", outputFilePath, e);
            return null;
        }
    }

    // Create export file
    private Path createFile(String filePrefix, String outputDir) {
        String filename = String.join("_", List.of(
                filePrefix,
                String.valueOf(LocalDateTime.now().toEpochSecond(OffsetDateTime.now(ZoneId.systemDefault()).getOffset()))
        ));
        Path filePath = Path.of(outputDir, filename + ".csv");

        try {
            // Create parent directories if they don't exist yet
            if (filePath.getParent() != null) {
                Files.createDirectories(filePath.getParent());
            }

            // Check if the file already exists before creating it
            if (!Files.exists(filePath)) {
                return Files.createFile(filePath);
            }
        } catch (IOException e) {
            log.error("unable to create file", e);
        }

        // Returns the existing file path
        return filePath;
    }

    private String getTransactionDataByToken(
            String token, NormalizedTransaction txn,
            Map<TxnCategory, String> categoryMapping,
            ExportType exportType, DateTimeFormatter dateTimeFormatter
    ) throws UnsupportedOperationException {
        return switch (token.toLowerCase()) {
            case "title" -> txnTitle(txn);
            case "lend_borrow_status" -> lendOrBorrowStatus(txn);
            case "myshare" -> String.valueOf(myShareAmount(txn, exportType));
            case "total_amount" -> String.valueOf(totalAmount(txn, exportType));
            case "date" -> txn.getDatetime() != null ? dateTimeFormatter.format(txn.getDatetime()) : "";
            case "category" -> userDefinedCategory(categoryMapping, txn.getCategory());
            case "source" -> txn.getCounterparty() != null ? txn.getCounterparty() : "";
            case "id" -> txn.getId() != null ? txn.getId().toString() : "";
            case "direction" -> txn.getDirection() != null ? txn.getDirection().name() : "";
            case "instrument" -> txn.getInstrumentId() != null ? txn.getInstrumentId() : "";
            case "statement_id" -> txn.getStatementId() != null ? txn.getStatementId().toString() : "";
            case "remarks" -> txn.getReviewRemarks() != null ? txn.getReviewRemarks() : "";
            case "reference" -> txn.getBankReference() != null ? txn.getBankReference() : "";
            case "mode" -> txn.getMode() != null ? txn.getMode().name() : "";
            case "type" -> txn.getType() != null ? txn.getType().name() : "";
            default -> throw new UnsupportedOperationException("Field token '" + token + "' is not supported");
        };
    }

    private String txnTitle(NormalizedTransaction txn) {
        if (txn.getReviewRemarks() != null && !txn.getReviewRemarks().isBlank()) {
            return txn.getReviewRemarks();
        }
        if (txn.getUserComment() != null && !txn.getUserComment().isBlank()) {
            return txn.getUserComment();
        }
        String counterparty = txn.getCounterparty() != null ? txn.getCounterparty() : "";
        String counterpartyId = txn.getCounterpartyId() != null && !txn.getCounterpartyId().isBlank()
                ? " | " + txn.getCounterpartyId()
                : "";
        String result = (counterparty + counterpartyId).trim();
        return result.isBlank() ? "Unknown" : result;
    }

    private String userDefinedCategory(Map<TxnCategory, String> categoryMapping, TxnCategory category) {
        if (category == null) {
            log.warn("Invalid category: {}", category);
            return "";
        }
        if (categoryMapping == null || categoryMapping.isEmpty()
                || categoryMapping.get(category) == null || categoryMapping.get(category).isEmpty()) {
            return category.toString();
        }
        return categoryMapping.get(category);
    }

    private double myShareAmount(NormalizedTransaction txn, ExportType exportType) {
        double amount = txn.getMyShare() != null ? txn.getMyShare() : txn.getAmount();
        return applySign(amount, txn.getDirection(), exportType);
    }

    private String lendOrBorrowStatus(NormalizedTransaction txn) {
        if (txn.getType() == null) {
            return "";
        }
        return switch (txn.getType()) {
            case LEND, BORROW -> "Pending";
            case LEND_REPAYMENT, BORROW_REPAYMENT -> "Settled";
            default -> "";
        };
    }

    private double totalAmount(NormalizedTransaction txn, ExportType exportType) {
        return applySign(txn.getAmount(), txn.getDirection(), exportType);
    }

    private double applySign(double amount, TxnDirection direction, ExportType exportType) {
        if (exportType == ExportType.PURCHASE) {
            // Expense tracker: Purchases (Debit) are positive (+), Refunds (Credit) are negative (-)
            return direction == TxnDirection.CREDIT ? -1 * amount : amount;
        }
        if (exportType == ExportType.CONSOLIDATED) {
            // Bank cashflow convention: Inflows (Credit) are positive (+), Outflows (Debit) are negative (-)
            return direction == TxnDirection.CREDIT ? amount : -1 * amount;
        }
        // Specific single-purpose files (INCOME, INVEST, etc.): positive magnitude
        return amount;
    }
}
