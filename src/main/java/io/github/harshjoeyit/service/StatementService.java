package io.github.harshjoeyit.service;

import io.github.harshjoeyit.core.model.Instrument;
import io.github.harshjoeyit.core.model.StatementType;
import io.github.harshjoeyit.core.dedup.DeduplicationResult;
import io.github.harshjoeyit.core.dedup.TransactionDeduplicationEngine;
import io.github.harshjoeyit.core.mapping.TransactionMapper;
import io.github.harshjoeyit.core.model.FileType;
import io.github.harshjoeyit.core.model.NormalizedTransaction;
import io.github.harshjoeyit.core.model.Statement;
import io.github.harshjoeyit.core.parse.Parser;
import io.github.harshjoeyit.core.parse.PdfParser;
import io.github.harshjoeyit.core.parse.PdfPasswordResolver;
import io.github.harshjoeyit.core.parse.bob.pdf.BobAccountStatementParser;
import io.github.harshjoeyit.core.parse.hdfc.delimited.HdfcAccountStatementParser;
import io.github.harshjoeyit.core.parse.hdfc.delimited.HdfcCreditCardStatementParser;
import io.github.harshjoeyit.core.parse.hdfc.pdf.HdfcCreditCardPdfStatementParser;
import io.github.harshjoeyit.core.parse.icici.pdf.IciciCreditCardStatementParser;
import io.github.harshjoeyit.core.parse.scapia.delimited.ScapiaCreditCardStatementParser;
import io.github.harshjoeyit.core.repository.StatementRepository;
import io.github.harshjoeyit.core.repository.TransactionRepository;
import io.github.harshjoeyit.core.model.StatementImportResult;
import io.github.harshjoeyit.settings.model.AppSettingKey;
import io.github.harshjoeyit.settings.service.SettingsService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
public class StatementService {

    private final HdfcAccountStatementParser hdfcAccountParser;
    private final HdfcCreditCardStatementParser hdfcCreditCardParser;
    private final HdfcCreditCardPdfStatementParser hdfcCreditCardPdfParser;
    private final ScapiaCreditCardStatementParser scapiaCreditCardParser;
    private final IciciCreditCardStatementParser iciciCreditCardParser;
    private final BobAccountStatementParser bobAccountParser;
    private final StatementRepository statementRepository;
    private final TransactionRepository transactionRepository;
    private final TransactionDeduplicationEngine deduplicationEngine;
    private final TransactionMapper mapper;
    private final SettingsService settingsService;
    private final InstrumentService instrumentService;
    private final PdfPasswordResolver pdfPasswordResolver;

    public StatementService(
            HdfcAccountStatementParser hdfcAccountParser,
            HdfcCreditCardStatementParser hdfcCreditCardParser,
            HdfcCreditCardPdfStatementParser hdfcCreditCardPdfParser,
            ScapiaCreditCardStatementParser scapiaCreditCardParser,
            IciciCreditCardStatementParser iciciCreditCardParser,
            BobAccountStatementParser bobAccountParser,
            TransactionMapper mapper,
            StatementRepository statementRepository,
            TransactionRepository transactionRepository,
            TransactionDeduplicationEngine deduplicationEngine) {
        this(hdfcAccountParser, hdfcCreditCardParser, hdfcCreditCardPdfParser, scapiaCreditCardParser,
                iciciCreditCardParser, bobAccountParser, mapper, statementRepository, transactionRepository,
                deduplicationEngine, null, null, new PdfPasswordResolver());
    }

    @Autowired
    public StatementService(
            HdfcAccountStatementParser hdfcAccountParser,
            HdfcCreditCardStatementParser hdfcCreditCardParser,
            HdfcCreditCardPdfStatementParser hdfcCreditCardPdfParser,
            ScapiaCreditCardStatementParser scapiaCreditCardParser,
            IciciCreditCardStatementParser iciciCreditCardParser,
            BobAccountStatementParser bobAccountParser,
            TransactionMapper mapper,
            StatementRepository statementRepository,
            TransactionRepository transactionRepository,
            TransactionDeduplicationEngine deduplicationEngine,
            SettingsService settingsService,
            InstrumentService instrumentService,
            PdfPasswordResolver pdfPasswordResolver) {
        this.hdfcAccountParser = hdfcAccountParser;
        this.hdfcCreditCardParser = hdfcCreditCardParser;
        this.hdfcCreditCardPdfParser = hdfcCreditCardPdfParser;
        this.scapiaCreditCardParser = scapiaCreditCardParser;
        this.iciciCreditCardParser = iciciCreditCardParser;
        this.bobAccountParser = bobAccountParser;
        this.mapper = mapper;
        this.statementRepository = statementRepository;
        this.transactionRepository = transactionRepository;
        this.deduplicationEngine = deduplicationEngine;
        this.settingsService = settingsService;
        this.instrumentService = instrumentService;
        this.pdfPasswordResolver = pdfPasswordResolver != null ? pdfPasswordResolver : new PdfPasswordResolver();
    }

    public List<String> resolvePdfPasswordCandidates(StatementType statementType, String instrumentId) {
        String userName = settingsService != null
                ? settingsService.getSetting(AppSettingKey.USER_NAME).orElse(null)
                : null;
        String userDob = settingsService != null
                ? settingsService.getSetting(AppSettingKey.USER_DOB).orElse(null)
                : null;
        String lastFourDigits = instrumentService != null
                ? instrumentService.findById(instrumentId).map(Instrument::lastFourDigits).orElse(null)
                : null;
        return pdfPasswordResolver.resolveCandidates(statementType, userName, userDob, lastFourDigits);
    }

    public StatementImportResult importStatement(
            File file, FileType fileType, StatementType type, String instrumentId
    ) throws IOException {
        return importStatement(file, fileType, type, instrumentId, null);
    }

    public StatementImportResult importStatement(
            File file, FileType fileType, StatementType type, String instrumentId, String password
    ) throws IOException {

        // Parse
        List<NormalizedTransaction> incomingTxns = parseStatement(file, fileType, type, password);

        // Check for duplicates
        DeduplicationResult dedupResult = deduplicationEngine.deduplicate(instrumentId, incomingTxns);

        Statement newStatement = null;

        if (!dedupResult.hasCrossInstrumentCollision()
                && !dedupResult.isFullDuplicate()
                && !dedupResult.newTransactions().isEmpty()
        ) {
            // Create new statement
            newStatement = createStatement(fileType, file, instrumentId);
            Long statementId = newStatement.id();

            // Link new transactions to this statement and instrument
            List<NormalizedTransaction> newTxns = dedupResult.newTransactions();
            newTxns.forEach(txn -> {
                txn.setInstrumentId(instrumentId);
                txn.setStatementId(statementId);
            });

            // Enrich and persist new transactions
            List<NormalizedTransaction> enrichedTxns = mapper.enrich(newTxns);
            transactionRepository.saveTransactions(enrichedTxns);
        }

        return new StatementImportResult(newStatement, dedupResult);
    }

    private List<NormalizedTransaction> parseStatement(
            File file, FileType fileType, StatementType type, String password
    ) throws IOException {
        if (fileType == null) {
            throw new IllegalArgumentException("File type is required");
        }

        return switch (fileType) {
            case DELIMITED -> {
                Parser parser = resolveDelimitedParser(type);
                try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
                    yield parser.parseDelimited(reader);
                }
            }
            case PDF -> {
                PdfParser pdfParser = resolvePdfParser(type);
                yield pdfParser.parsePdf(file, password);
            }
        };
    }

    private Parser resolveDelimitedParser(StatementType type) {
        return switch (type) {
            case HDFC_ACC -> hdfcAccountParser;
            case HDFC_CC -> hdfcCreditCardParser;
            case SCAPIA_CC -> scapiaCreditCardParser;
            case ICICI_CC, BOB_ACC -> throw new UnsupportedOperationException(
                    "Delimited/CSV format is not supported for " + type);
        };
    }

    private PdfParser resolvePdfParser(StatementType type) {
        return switch (type) {
            case ICICI_CC -> iciciCreditCardParser;
            case BOB_ACC -> bobAccountParser;
            case HDFC_CC -> hdfcCreditCardPdfParser;
            case HDFC_ACC, SCAPIA_CC -> throw new UnsupportedOperationException(
                    "PDF format is not supported for " + type);
        };
    }

    private Statement createStatement(FileType fileType, File file, String instrumentId) {
        if (fileType == null || file == null || instrumentId == null || instrumentId.isBlank()) {
            return null;
        }

        Statement statement = Statement.builder()
                .fileType(fileType)
                .filePath(file.getAbsolutePath())
                .instrumentId(instrumentId)
                .createdAt(LocalDateTime.now())
                .build();

        return statementRepository.saveStatement(statement);
    }

    public record StatementSummary(
            Statement statement,
            int totalTransactions,
            int pendingTransactions
    ) {}

    public List<StatementSummary> getStatementSummaries(int limit) {
        int max = limit > 0 ? limit : 3;
        return statementRepository.findAll()
                .stream()
                .limit(max)
                .map(statement -> {
                    int total = transactionRepository.findByStatementId(statement.id()).size();
                    int pending = transactionRepository.findPendingReviewTransactionsByStatementId(statement.id()).size();
                    return new StatementSummary(statement, total, pending);
                })
                .toList();
    }
}
