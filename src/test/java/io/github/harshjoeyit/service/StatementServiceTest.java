package io.github.harshjoeyit.service;

import io.github.harshjoeyit.core.model.StatementType;
import io.github.harshjoeyit.core.dedup.DeduplicationResult;
import io.github.harshjoeyit.core.dedup.TransactionDeduplicationEngine;
import io.github.harshjoeyit.core.mapping.TransactionMapper;
import io.github.harshjoeyit.core.model.FileType;
import io.github.harshjoeyit.core.model.NormalizedTransaction;
import io.github.harshjoeyit.core.model.Statement;
import io.github.harshjoeyit.core.model.StatementReviewStatus;
import io.github.harshjoeyit.core.model.TxnReviewStatus;
import io.github.harshjoeyit.core.parse.bob.pdf.BobAccountStatementParser;
import io.github.harshjoeyit.core.parse.exception.PdfPasswordException;
import io.github.harshjoeyit.core.parse.hdfc.delimited.HdfcAccountStatementParser;
import io.github.harshjoeyit.core.parse.hdfc.delimited.HdfcCreditCardStatementParser;
import io.github.harshjoeyit.core.parse.hdfc.pdf.HdfcCreditCardPdfStatementParser;
import io.github.harshjoeyit.core.parse.icici.pdf.IciciCreditCardStatementParser;
import io.github.harshjoeyit.core.parse.scapia.delimited.ScapiaCreditCardStatementParser;
import io.github.harshjoeyit.core.repository.StatementRepository;
import io.github.harshjoeyit.core.repository.TransactionRepository;
import io.github.harshjoeyit.core.model.StatementImportResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StatementServiceTest {

    @Mock
    private HdfcAccountStatementParser hdfcAccountParser;
    @Mock
    private HdfcCreditCardStatementParser hdfcCreditCardParser;
    @Mock
    private HdfcCreditCardPdfStatementParser hdfcCreditCardPdfParser;
    @Mock
    private ScapiaCreditCardStatementParser scapiaCreditCardParser;
    @Mock
    private IciciCreditCardStatementParser iciciCreditCardParser;
    @Mock
    private BobAccountStatementParser bobAccountParser;
    @Mock
    private TransactionMapper mapper;
    @Mock
    private StatementRepository statementRepository;
    @Mock
    private TransactionRepository transactionRepository;
    @Mock
    private TransactionDeduplicationEngine deduplicationEngine;

    private StatementService statementService;

    @BeforeEach
    void setUp() {
        statementService = new StatementService(
                hdfcAccountParser,
                hdfcCreditCardParser,
                hdfcCreditCardPdfParser,
                scapiaCreditCardParser,
                iciciCreditCardParser,
                bobAccountParser,
                mapper,
                statementRepository,
                transactionRepository,
                deduplicationEngine
        );
    }

    @Test
    void getStatementSummaries_returnsSummariesWithTransactionCounts_respectingLimit() {
        Long stmt1Id = 1L;
        Long stmt2Id = 2L;
        Long stmt3Id = 3L;
        Long stmt4Id = 4L;

        Statement stmt1 = Statement.builder().id(stmt1Id).instrumentId("ACC1").createdAt(LocalDateTime.now()).build();
        Statement stmt2 = Statement.builder().id(stmt2Id).instrumentId("ACC2").createdAt(LocalDateTime.now().minusHours(1)).build();
        Statement stmt3 = Statement.builder().id(stmt3Id).instrumentId("ACC3").createdAt(LocalDateTime.now().minusHours(2)).build();
        Statement stmt4 = Statement.builder().id(stmt4Id).instrumentId("ACC4").createdAt(LocalDateTime.now().minusHours(3)).build();

        when(statementRepository.findAll()).thenReturn(List.of(stmt1, stmt2, stmt3, stmt4));

        NormalizedTransaction pendingTxn = NormalizedTransaction.builder().statementId(stmt1Id).reviewStatus(TxnReviewStatus.PENDING).build();
        NormalizedTransaction reviewedTxn = NormalizedTransaction.builder().statementId(stmt1Id).reviewStatus(TxnReviewStatus.MANUAL_REVIEWED).build();

        when(transactionRepository.findByStatementId(stmt1Id)).thenReturn(List.of(pendingTxn, reviewedTxn));
        when(transactionRepository.findPendingReviewTransactionsByStatementId(stmt1Id)).thenReturn(List.of(pendingTxn));

        when(transactionRepository.findByStatementId(stmt2Id)).thenReturn(List.of());
        when(transactionRepository.findPendingReviewTransactionsByStatementId(stmt2Id)).thenReturn(List.of());

        // Limit = 2
        List<StatementService.StatementSummary> summaries = statementService.getStatementSummaries(2);

        assertThat(summaries).hasSize(2);
        assertThat(summaries.get(0).statement()).isEqualTo(stmt1);
        assertThat(summaries.get(0).totalTransactions()).isEqualTo(2);
        assertThat(summaries.get(0).pendingTransactions()).isEqualTo(1);

        assertThat(summaries.get(1).statement()).isEqualTo(stmt2);
        assertThat(summaries.get(1).totalTransactions()).isZero();
        assertThat(summaries.get(1).pendingTransactions()).isZero();
    }

    @Test
    void getStatementSummaries_defaultLimitIsThree_whenLimitIsZeroOrNegative() {
        Statement stmt1 = Statement.builder().id(1L).createdAt(LocalDateTime.now()).build();
        Statement stmt2 = Statement.builder().id(2L).createdAt(LocalDateTime.now()).build();
        Statement stmt3 = Statement.builder().id(3L).createdAt(LocalDateTime.now()).build();
        Statement stmt4 = Statement.builder().id(4L).createdAt(LocalDateTime.now()).build();

        when(statementRepository.findAll()).thenReturn(List.of(stmt1, stmt2, stmt3, stmt4));
        when(transactionRepository.findByStatementId(org.mockito.ArgumentMatchers.any())).thenReturn(Collections.emptyList());
        when(transactionRepository.findPendingReviewTransactionsByStatementId(org.mockito.ArgumentMatchers.any())).thenReturn(Collections.emptyList());

        List<StatementService.StatementSummary> summaries = statementService.getStatementSummaries(0);
        assertThat(summaries).hasSize(3);
    }

    @Test
    void importStatement_crossInstrumentCollision_doesNotCreateStatementOrSaveTransactions(@org.junit.jupiter.api.io.TempDir java.nio.file.Path tempDir) throws Exception {
        java.io.File tempFile = java.nio.file.Files.createFile(tempDir.resolve("test.csv")).toFile();
        NormalizedTransaction parsed = NormalizedTransaction.builder().datetime(LocalDateTime.now()).amount(100.0).build();
        when(hdfcAccountParser.parseDelimited(any())).thenReturn(List.of(parsed));

        DeduplicationResult collisionResult = new DeduplicationResult(
                List.of(),
                List.of(),
                List.of(),
                "HDFC_SALARY"
        );
        when(deduplicationEngine.deduplicate("HDFC_SAVINGS", List.of(parsed))).thenReturn(collisionResult);

        StatementImportResult result = statementService.importStatement(
                tempFile, FileType.DELIMITED, io.github.harshjoeyit.core.model.StatementType.HDFC_ACC, "HDFC_SAVINGS");

        assertThat(result.statement()).isNull();
        assertThat(result.dedupResult().hasCrossInstrumentCollision()).isTrue();
        assertThat(result.dedupResult().crossInstrumentCollision()).isEqualTo("HDFC_SALARY");
        verifyNoInteractions(statementRepository);
        verifyNoInteractions(transactionRepository);
    }

    @Test
    void importStatement_fullDuplicate_doesNotCreateStatementOrSaveTransactions(@org.junit.jupiter.api.io.TempDir java.nio.file.Path tempDir) throws Exception {
        java.io.File tempFile = java.nio.file.Files.createFile(tempDir.resolve("test.csv")).toFile();
        NormalizedTransaction parsed = NormalizedTransaction.builder().datetime(LocalDateTime.now()).amount(100.0).build();
        when(hdfcAccountParser.parseDelimited(any())).thenReturn(List.of(parsed));

        DeduplicationResult fullDupResult = new DeduplicationResult(
                List.of(),
                List.of(new io.github.harshjoeyit.core.dedup.DuplicateMatch(parsed, parsed)),
                List.of(),
                null
        );
        when(deduplicationEngine.deduplicate("HDFC_SAVINGS", List.of(parsed))).thenReturn(fullDupResult);

        StatementImportResult result = statementService.importStatement(
                tempFile, FileType.DELIMITED, io.github.harshjoeyit.core.model.StatementType.HDFC_ACC, "HDFC_SAVINGS");

        assertThat(result.statement()).isNull();
        assertThat(result.dedupResult().isFullDuplicate()).isTrue();
        verifyNoInteractions(statementRepository);
        verifyNoInteractions(transactionRepository);
    }

    @Test
    void importStatement_withNewTransactions_createsStatementEnrichesAndSavesTransactions(@org.junit.jupiter.api.io.TempDir java.nio.file.Path tempDir) throws Exception {
        java.io.File tempFile = java.nio.file.Files.createFile(tempDir.resolve("test.csv")).toFile();
        NormalizedTransaction parsed = NormalizedTransaction.builder().datetime(LocalDateTime.now()).amount(100.0).build();
        when(hdfcAccountParser.parseDelimited(any())).thenReturn(List.of(parsed));

        DeduplicationResult newTxnResult = new DeduplicationResult(
                List.of(parsed),
                List.of(),
                List.of(),
                null
        );
        when(deduplicationEngine.deduplicate("HDFC_SAVINGS", List.of(parsed))).thenReturn(newTxnResult);
        when(mapper.enrich(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(statementRepository.saveStatement(any())).thenAnswer(invocation -> {
            Statement s = invocation.getArgument(0);
            return s.toBuilder().id(1L).build();
        });

        StatementImportResult result = statementService.importStatement(
                tempFile, FileType.DELIMITED, io.github.harshjoeyit.core.model.StatementType.HDFC_ACC, "HDFC_SAVINGS");

        assertThat(result.statement()).isNotNull();
        assertThat(result.statement().instrumentId()).isEqualTo("HDFC_SAVINGS");
        assertThat(parsed.getInstrumentId()).isEqualTo("HDFC_SAVINGS");
        assertThat(parsed.getStatementId()).isEqualTo(result.statement().id());

        verify(statementRepository).saveStatement(any());
        verify(transactionRepository).saveTransactions(List.of(parsed));
    }

    @Test
    void importStatement_pdfForIciciCc_parsesWithPasswordAndSavesStatement(@org.junit.jupiter.api.io.TempDir java.nio.file.Path tempDir) throws Exception {
        java.io.File pdfFile = java.nio.file.Files.createFile(tempDir.resolve("icici.pdf")).toFile();
        NormalizedTransaction parsed = NormalizedTransaction.builder().datetime(LocalDateTime.now()).amount(300.0).build();
        when(iciciCreditCardParser.parsePdf(pdfFile, "secret")).thenReturn(List.of(parsed));

        DeduplicationResult newTxnResult = new DeduplicationResult(
                List.of(parsed),
                List.of(),
                List.of(),
                null
        );
        when(deduplicationEngine.deduplicate("ICICI_RUBYX", List.of(parsed))).thenReturn(newTxnResult);
        when(mapper.enrich(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(statementRepository.saveStatement(any())).thenAnswer(invocation -> {
            Statement s = invocation.getArgument(0);
            return s.toBuilder().id(2L).build();
        });

        StatementImportResult result = statementService.importStatement(
                pdfFile, FileType.PDF, io.github.harshjoeyit.core.model.StatementType.ICICI_CC, "ICICI_RUBYX", "secret");

        assertThat(result.statement()).isNotNull();
        assertThat(result.statement().fileType()).isEqualTo(FileType.PDF);
        assertThat(result.statement().instrumentId()).isEqualTo("ICICI_RUBYX");
        verify(iciciCreditCardParser).parsePdf(pdfFile, "secret");
        verify(statementRepository).saveStatement(any());
        verify(transactionRepository).saveTransactions(List.of(parsed));
    }

    @Test
    void importStatement_pdfForUnsupportedStatementType_throwsUnsupportedOperationException(@org.junit.jupiter.api.io.TempDir java.nio.file.Path tempDir) throws Exception {
        java.io.File pdfFile = java.nio.file.Files.createFile(tempDir.resolve("hdfc.pdf")).toFile();

        assertThatThrownBy(() -> statementService.importStatement(
                pdfFile, FileType.PDF, io.github.harshjoeyit.core.model.StatementType.HDFC_ACC, "HDFC_SAVINGS", null))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("PDF format is not supported");
    }

    @Test
    void importStatement_delimitedForIciciCc_throwsUnsupportedOperationException(@org.junit.jupiter.api.io.TempDir java.nio.file.Path tempDir) throws Exception {
        java.io.File csvFile = java.nio.file.Files.createFile(tempDir.resolve("icici.csv")).toFile();

        assertThatThrownBy(() -> statementService.importStatement(
                csvFile, FileType.DELIMITED, io.github.harshjoeyit.core.model.StatementType.ICICI_CC, "ICICI_RUBYX"))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("Delimited/CSV format is not supported");
    }

    @Test
    void importStatement_whenPdfPasswordExceptionThrown_propagatesWithoutSaving(@org.junit.jupiter.api.io.TempDir java.nio.file.Path tempDir) throws Exception {
        java.io.File pdfFile = java.nio.file.Files.createFile(tempDir.resolve("locked.pdf")).toFile();
        when(iciciCreditCardParser.parsePdf(pdfFile, null))
                .thenThrow(new PdfPasswordException("PDF file is password-protected", false));

        assertThatThrownBy(() -> statementService.importStatement(
                pdfFile, FileType.PDF, StatementType.ICICI_CC, "ICICI_RUBYX", null))
                .isInstanceOf(PdfPasswordException.class);

        verifyNoInteractions(statementRepository);
        verifyNoInteractions(transactionRepository);
    }

    @Test
    void importStatement_pdfForBobAcc_parsesWithPasswordAndSavesStatement(@org.junit.jupiter.api.io.TempDir java.nio.file.Path tempDir) throws Exception {
        java.io.File pdfFile = java.nio.file.Files.createFile(tempDir.resolve("bob.pdf")).toFile();
        NormalizedTransaction parsed = NormalizedTransaction.builder().datetime(LocalDateTime.now()).amount(450.0).build();
        when(bobAccountParser.parsePdf(pdfFile, "secret")).thenReturn(List.of(parsed));

        DeduplicationResult newTxnResult = new DeduplicationResult(
                List.of(parsed),
                List.of(),
                List.of(),
                null
        );
        when(deduplicationEngine.deduplicate("BOB_SAVINGS", List.of(parsed))).thenReturn(newTxnResult);
        when(mapper.enrich(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(statementRepository.saveStatement(any())).thenAnswer(invocation -> {
            Statement s = invocation.getArgument(0);
            return s.toBuilder().id(3L).build();
        });

        StatementImportResult result = statementService.importStatement(
                pdfFile, FileType.PDF, StatementType.BOB_ACC, "BOB_SAVINGS", "secret");

        assertThat(result.statement()).isNotNull();
        assertThat(result.statement().fileType()).isEqualTo(FileType.PDF);
        assertThat(result.statement().instrumentId()).isEqualTo("BOB_SAVINGS");
        verify(bobAccountParser).parsePdf(pdfFile, "secret");
        verify(statementRepository).saveStatement(any());
        verify(transactionRepository).saveTransactions(List.of(parsed));
    }

    @Test
    void importStatement_delimitedForBobAcc_throwsUnsupportedOperationException(@org.junit.jupiter.api.io.TempDir java.nio.file.Path tempDir) throws Exception {
        java.io.File csvFile = java.nio.file.Files.createFile(tempDir.resolve("bob.csv")).toFile();

        assertThatThrownBy(() -> statementService.importStatement(
                csvFile, FileType.DELIMITED, StatementType.BOB_ACC, "BOB_SAVINGS"))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("Delimited/CSV format is not supported");
    }

    @Test
    void importStatement_pdfForHdfcCc_parsesWithPasswordAndSavesStatement(@org.junit.jupiter.api.io.TempDir java.nio.file.Path tempDir) throws Exception {
        java.io.File pdfFile = java.nio.file.Files.createFile(tempDir.resolve("hdfc-cc.pdf")).toFile();
        NormalizedTransaction parsed = NormalizedTransaction.builder().datetime(LocalDateTime.now()).amount(954.0).build();
        when(hdfcCreditCardPdfParser.parsePdf(pdfFile, "secret")).thenReturn(List.of(parsed));

        DeduplicationResult newTxnResult = new DeduplicationResult(
                List.of(parsed),
                List.of(),
                List.of(),
                null
        );
        when(deduplicationEngine.deduplicate("HDFC_MILLENNIA", List.of(parsed))).thenReturn(newTxnResult);
        when(mapper.enrich(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(statementRepository.saveStatement(any())).thenAnswer(invocation -> {
            Statement s = invocation.getArgument(0);
            return s.toBuilder().id(4L).build();
        });

        StatementImportResult result = statementService.importStatement(
                pdfFile, FileType.PDF, StatementType.HDFC_CC, "HDFC_MILLENNIA", "secret");

        assertThat(result.statement()).isNotNull();
        assertThat(result.statement().fileType()).isEqualTo(FileType.PDF);
        assertThat(result.statement().instrumentId()).isEqualTo("HDFC_MILLENNIA");
        verify(hdfcCreditCardPdfParser).parsePdf(pdfFile, "secret");
        verify(statementRepository).saveStatement(any());
        verify(transactionRepository).saveTransactions(List.of(parsed));
    }
}
