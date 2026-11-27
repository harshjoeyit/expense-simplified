package io.github.harshjoeyit.core.repository;

import io.github.harshjoeyit.core.model.*;
import io.github.harshjoeyit.core.parse.model.CounterpartyType;
import io.github.harshjoeyit.core.parse.model.TxnDirection;
import io.github.harshjoeyit.core.parse.model.TxnMode;
import io.github.harshjoeyit.core.parse.model.TxnType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.support.DependencyInjectionTestExecutionListener;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "app.persistence=sqlite",
        "spring.shell.interactive.enabled=false",
        "spring.datasource.url=jdbc:sqlite:target/test-expense-simplified.db?journal_mode=WAL&foreign_keys=ON"
})
@TestExecutionListeners(listeners = {
        DependencyInjectionTestExecutionListener.class
})
class JdbcTransactionRepositoryTest {

    @Autowired
    private JdbcTransactionRepository transactionRepository;

    @Autowired
    private JdbcStatementRepository statementRepository;

    @Autowired
    private JdbcClient jdbcClient;

    private Long statementId;
    private final AtomicLong txnIdSeq = new AtomicLong(1);

    @BeforeEach
    void setUp() {
        jdbcClient.sql("DELETE FROM transaction_splits").update();
        jdbcClient.sql("DELETE FROM transactions").update();
        jdbcClient.sql("DELETE FROM statements").update();

        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);

        Statement statement = Statement.builder()
                .fileType(FileType.DELIMITED)
                .filePath("/test/statement.csv")
                .instrumentId("HDFC_ACC")
                .reviewStatus(StatementReviewStatus.PENDING_REVIEW)
                .createdAt(now)
                .updatedAt(now)
                .build();

        statement = statementRepository.saveStatement(statement);
        statementId = statement.id();
    }

    private NormalizedTransaction buildSampleTransaction(Long txnId, LocalDateTime datetime, TxnReviewStatus status) {
        return NormalizedTransaction.builder()
                .id(txnId)
                .statementId(statementId)
                .instrumentId("HDFC_ACC")
                .datetime(datetime)
                .valueDatetime(datetime.plusDays(1))
                .amount(1250.50)
                .myShare(625.25)
                .direction(TxnDirection.DEBIT)
                .type(TxnType.PURCHASE)
                .mode(TxnMode.UPI)
                .category(TxnCategory.FOOD)
                .counterparty("Swiggy")
                .counterpartyId("swiggy@hdfc")
                .counterpartyType(CounterpartyType.MERCHANT)
                .userComment("Dinner order")
                .bankReference("UPI12345678")
                .reviewStatus(status)
                .reviewRemarks("Auto matched")
                .rawTxn("2026-10-31,Swiggy,1250.50")
                .createdAt(datetime)
                .updatedAt(datetime)
                .build();
    }

    @Test
    void saveAndFindById_returnsPersistedTransaction() {
        Long txnId = txnIdSeq.incrementAndGet();
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);
        NormalizedTransaction txn = buildSampleTransaction(txnId, now, TxnReviewStatus.PENDING);

        transactionRepository.saveTransaction(txn);

        Optional<NormalizedTransaction> found = transactionRepository.findById(txnId);
        assertThat(found).isPresent();
        NormalizedTransaction actual = found.get();
        assertThat(actual.getId()).isEqualTo(txnId);
        assertThat(actual.getStatementId()).isEqualTo(statementId);
        assertThat(actual.getInstrumentId()).isEqualTo("HDFC_ACC");
        assertThat(actual.getAmount()).isEqualTo(1250.50);
        assertThat(actual.getMyShare()).isEqualTo(625.25);
        assertThat(actual.getDirection()).isEqualTo(TxnDirection.DEBIT);
        assertThat(actual.getType()).isEqualTo(TxnType.PURCHASE);
        assertThat(actual.getMode()).isEqualTo(TxnMode.UPI);
        assertThat(actual.getCategory()).isEqualTo(TxnCategory.FOOD);
        assertThat(actual.getCounterparty()).isEqualTo("Swiggy");
        assertThat(actual.getCounterpartyId()).isEqualTo("swiggy@hdfc");
        assertThat(actual.getCounterpartyType()).isEqualTo(CounterpartyType.MERCHANT);
        assertThat(actual.getUserComment()).isEqualTo("Dinner order");
        assertThat(actual.getBankReference()).isEqualTo("UPI12345678");
        assertThat(actual.getReviewStatus()).isEqualTo(TxnReviewStatus.PENDING);
        assertThat(actual.getReviewRemarks()).isEqualTo("Auto matched");
        assertThat(actual.getRawTxn()).isEqualTo("2026-10-31,Swiggy,1250.50");
    }

    @Test
    void saveTransaction_updatesExistingOnConflict_andPreservesCreatedAt() {
        Long txnId = txnIdSeq.incrementAndGet();
        LocalDateTime originalTime = LocalDateTime.now().minusHours(5).truncatedTo(ChronoUnit.SECONDS);
        NormalizedTransaction txn = buildSampleTransaction(txnId, originalTime, TxnReviewStatus.PENDING);

        transactionRepository.saveTransaction(txn);

        // Update fields: resolve transaction and attempt to change immutable bank fields
        txn.setCategory(TxnCategory.DINE_OUT_OR_ORDER);
        txn.setReviewStatus(TxnReviewStatus.MANUAL_REVIEWED);
        txn.setReviewRemarks("User confirmed dining");
        txn.setAmount(99999.0); // should NOT be updated in DB
        txn.setRawTxn("tampered raw txn"); // should NOT be updated in DB
        txn.setBankReference("TAMPERED_REF"); // should NOT be updated in DB
        transactionRepository.saveTransaction(txn);

        Optional<NormalizedTransaction> found = transactionRepository.findById(txnId);
        assertThat(found).isPresent();
        NormalizedTransaction updated = found.get();
        // Mutable fields updated:
        assertThat(updated.getCategory()).isEqualTo(TxnCategory.DINE_OUT_OR_ORDER);
        assertThat(updated.getReviewStatus()).isEqualTo(TxnReviewStatus.MANUAL_REVIEWED);
        assertThat(updated.getReviewRemarks()).isEqualTo("User confirmed dining");
        // Immutable bank fields preserved untouched:
        assertThat(updated.getAmount()).isEqualTo(1250.50);
        assertThat(updated.getRawTxn()).isEqualTo("2026-10-31,Swiggy,1250.50");
        assertThat(updated.getBankReference()).isEqualTo("UPI12345678");
        assertThat(updated.getCreatedAt()).isEqualTo(originalTime);
    }

    @Test
    void findByStatementId_returnsAllTransactionsForStatement() {
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);
        NormalizedTransaction txn1 = buildSampleTransaction(txnIdSeq.incrementAndGet(), now.minusHours(2), TxnReviewStatus.PENDING);
        NormalizedTransaction txn2 = buildSampleTransaction(txnIdSeq.incrementAndGet(), now.minusHours(1), TxnReviewStatus.AUTO_REVIEWED);

        transactionRepository.saveTransactions(List.of(txn1, txn2));

        List<NormalizedTransaction> txns = transactionRepository.findByStatementId(statementId);
        assertThat(txns).hasSize(2);
        assertThat(txns.get(0).getId()).isEqualTo(txn1.getId());
        assertThat(txns.get(1).getId()).isEqualTo(txn2.getId());
    }

    @Test
    void findPendingReviewTransactionsByStatementId_returnsOnlyPendingInChronologicalOrder() {
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);
        NormalizedTransaction olderPending = buildSampleTransaction(txnIdSeq.incrementAndGet(), now.minusHours(2), TxnReviewStatus.PENDING);
        NormalizedTransaction newerPending = buildSampleTransaction(txnIdSeq.incrementAndGet(), now.minusHours(1), TxnReviewStatus.PENDING);
        NormalizedTransaction reviewed = buildSampleTransaction(txnIdSeq.incrementAndGet(), now.minusHours(3), TxnReviewStatus.MANUAL_REVIEWED);

        transactionRepository.saveTransactions(List.of(newerPending, reviewed, olderPending));

        List<NormalizedTransaction> pending = transactionRepository.findPendingReviewTransactionsByStatementId(statementId);
        assertThat(pending).hasSize(2);
        assertThat(pending.get(0).getId()).isEqualTo(olderPending.getId());
        assertThat(pending.get(1).getId()).isEqualTo(newerPending.getId());
    }

    @Test
    void findReviewedTransactionsByStatementId_returnsAutoAndManualReviewedInChronologicalOrder() {
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);
        NormalizedTransaction manualReviewed = buildSampleTransaction(txnIdSeq.incrementAndGet(), now.minusHours(2), TxnReviewStatus.MANUAL_REVIEWED);
        NormalizedTransaction autoReviewed = buildSampleTransaction(txnIdSeq.incrementAndGet(), now.minusHours(1), TxnReviewStatus.AUTO_REVIEWED);
        NormalizedTransaction pending = buildSampleTransaction(txnIdSeq.incrementAndGet(), now.minusHours(3), TxnReviewStatus.PENDING);

        transactionRepository.saveTransactions(List.of(autoReviewed, pending, manualReviewed));

        List<NormalizedTransaction> reviewed = transactionRepository.findReviewedTransactionsByStatementId(statementId);
        assertThat(reviewed).hasSize(2);
        assertThat(reviewed.get(0).getId()).isEqualTo(manualReviewed.getId());
        assertThat(reviewed.get(1).getId()).isEqualTo(autoReviewed.getId());
    }

    @Test
    void findByDateRange_returnsTransactionsWithinRangeSortedByDatetime() {
        LocalDateTime t1Time = LocalDateTime.parse("2024-08-01T10:00:00");
        LocalDateTime t2Time = LocalDateTime.parse("2024-08-15T15:30:00");
        LocalDateTime t3Time = LocalDateTime.parse("2024-08-31T20:00:00");
        LocalDateTime outTime = LocalDateTime.parse("2024-09-01T00:00:00");

        NormalizedTransaction t1 = buildSampleTransaction(txnIdSeq.incrementAndGet(), t1Time, TxnReviewStatus.PENDING);
        t1.setAmount(100.0);
        NormalizedTransaction t2 = buildSampleTransaction(txnIdSeq.incrementAndGet(), t2Time, TxnReviewStatus.PENDING);
        t2.setAmount(200.0);
        NormalizedTransaction t3 = buildSampleTransaction(txnIdSeq.incrementAndGet(), t3Time, TxnReviewStatus.PENDING);
        t3.setAmount(300.0);
        NormalizedTransaction outOfRange = buildSampleTransaction(txnIdSeq.incrementAndGet(), outTime, TxnReviewStatus.PENDING);
        outOfRange.setAmount(400.0);

        transactionRepository.saveTransactions(List.of(t3, t1, outOfRange, t2));

        List<NormalizedTransaction> result = transactionRepository.findByDateRange(
                LocalDateTime.parse("2024-08-01T00:00:00"),
                LocalDateTime.parse("2024-08-31T23:59:59")
        );

        assertThat(result).hasSize(3);
        assertThat(result).extracting(NormalizedTransaction::getAmount)
                .containsExactly(100.0, 200.0, 300.0);
    }

    @Test
    void findByDateRange_includesStartBoundaryAndExcludesEndBoundary() {
        LocalDateTime start = LocalDateTime.parse("2024-08-01T00:00:00");
        LocalDateTime end = LocalDateTime.parse("2024-09-01T00:00:00");

        NormalizedTransaction atStart = buildSampleTransaction(txnIdSeq.incrementAndGet(), start, TxnReviewStatus.PENDING);
        atStart.setAmount(10.0);
        NormalizedTransaction inside = buildSampleTransaction(txnIdSeq.incrementAndGet(), LocalDateTime.parse("2024-08-31T23:59:59"), TxnReviewStatus.PENDING);
        inside.setAmount(20.0);
        NormalizedTransaction atEnd = buildSampleTransaction(txnIdSeq.incrementAndGet(), end, TxnReviewStatus.PENDING);
        atEnd.setAmount(30.0);

        transactionRepository.saveTransactions(List.of(atStart, inside, atEnd));

        List<NormalizedTransaction> result = transactionRepository.findByDateRange(start, end);

        assertThat(result).extracting(NormalizedTransaction::getAmount)
                .containsExactly(10.0, 20.0);
        assertThat(result).noneMatch(t -> t.getDatetime().equals(end));
    }

    @Test
    void findByStatementIdAndDateRange_filtersByBothStatementAndDateRange() {
        LocalDateTime start = LocalDateTime.parse("2024-08-01T00:00:00");
        LocalDateTime end = LocalDateTime.parse("2024-09-01T00:00:00");
        Long targetStmtId = 101L;
        Long otherStmtId = 102L;

        jdbcClient.sql("INSERT OR IGNORE INTO statements (id, file_type, file_path, instrument_id, review_status, created_at, updated_at) " +
                "VALUES (101, 'DELIMITED', '/dummy1', 'INST1', 'PENDING_REVIEW', '2024-08-01T00:00:00', '2024-08-01T00:00:00')").update();
        jdbcClient.sql("INSERT OR IGNORE INTO statements (id, file_type, file_path, instrument_id, review_status, created_at, updated_at) " +
                "VALUES (102, 'DELIMITED', '/dummy2', 'INST2', 'PENDING_REVIEW', '2024-08-01T00:00:00', '2024-08-01T00:00:00')").update();

        NormalizedTransaction match = buildSampleTransaction(txnIdSeq.incrementAndGet(), LocalDateTime.parse("2024-08-15T12:00:00"), TxnReviewStatus.PENDING);
        match.setStatementId(targetStmtId);
        match.setAmount(100.0);

        NormalizedTransaction wrongDate = buildSampleTransaction(txnIdSeq.incrementAndGet(), LocalDateTime.parse("2024-09-15T12:00:00"), TxnReviewStatus.PENDING);
        wrongDate.setStatementId(targetStmtId);
        wrongDate.setAmount(200.0);

        NormalizedTransaction wrongStmt = buildSampleTransaction(txnIdSeq.incrementAndGet(), LocalDateTime.parse("2024-08-15T12:00:00"), TxnReviewStatus.PENDING);
        wrongStmt.setStatementId(otherStmtId);
        wrongStmt.setAmount(300.0);

        transactionRepository.saveTransactions(List.of(match, wrongDate, wrongStmt));

        List<NormalizedTransaction> result = transactionRepository.findByStatementIdAndDateRange(targetStmtId, start, end);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getId()).isEqualTo(match.getId());
        assertThat(result.get(0).getAmount()).isEqualTo(100.0);
    }

    @Test
    void saveTransaction_whenTypeIsNull_persistsSuccessfullyWithoutConstraintViolation() {
        Long txnId = txnIdSeq.incrementAndGet();
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);
        NormalizedTransaction txn = buildSampleTransaction(txnId, now, TxnReviewStatus.PENDING);
        txn.setType(null); // Unassigned type from bank account statement before review

        transactionRepository.saveTransaction(txn);

        Optional<NormalizedTransaction> found = transactionRepository.findById(txnId);
        assertThat(found).isPresent();
        assertThat(found.get().getType()).isNull();
        assertThat(found.get().getReviewStatus()).isEqualTo(TxnReviewStatus.PENDING);
    }
}
