package io.github.harshjoeyit.enrichment.service;

import io.github.harshjoeyit.core.model.NormalizedTransaction;
import io.github.harshjoeyit.core.model.Statement;
import io.github.harshjoeyit.core.model.StatementReviewStatus;
import io.github.harshjoeyit.core.parse.model.TxnDirection;
import io.github.harshjoeyit.core.repository.InMemoryStatementRepository;
import io.github.harshjoeyit.core.repository.InMemoryTransactionRepository;
import io.github.harshjoeyit.enrichment.client.ImapEmailReader;
import io.github.harshjoeyit.enrichment.config.EmailEnrichmentConfig;
import io.github.harshjoeyit.enrichment.config.EmailEnrichmentConfig.EmailAccountConfig;
import io.github.harshjoeyit.enrichment.matcher.TransactionReceiptMatcher;
import io.github.harshjoeyit.enrichment.model.EnrichmentStatus;
import io.github.harshjoeyit.enrichment.model.OrderReceipt;
import io.github.harshjoeyit.enrichment.model.OrderReceiptItem;
import io.github.harshjoeyit.enrichment.model.TransactionItem;
import io.github.harshjoeyit.enrichment.repository.InMemoryTransactionItemRepository;
import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.MessagingException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

class EnrichmentServiceTest {

    private InMemoryTransactionItemRepository itemRepository;
    private InMemoryTransactionRepository transactionRepository;
    private InMemoryStatementRepository statementRepository;
    private TransactionReceiptMatcher matcher;
    private StubEmailReader emailReader;

    @BeforeEach
    void setUp() {
        itemRepository = new InMemoryTransactionItemRepository();
        transactionRepository = new InMemoryTransactionRepository();
        statementRepository = new InMemoryStatementRepository();
        matcher = new TransactionReceiptMatcher();
        emailReader = new StubEmailReader();
    }

    @Test
    @DisplayName("enrichStatementAsync returns NOT_STARTED if plugin is disabled")
    void enrichStatementAsync_whenDisabled_marksNotStarted() {
        EmailEnrichmentConfig props = new EmailEnrichmentConfig(false, null, null, Collections.emptyList());
        EnrichmentService service = new EnrichmentService(
                props, emailReader, matcher, itemRepository, transactionRepository, statementRepository
        );

        Long stmtId = 1L;
        statementRepository.saveStatement(Statement.builder().id(stmtId).build());
        CompletableFuture<Void> future = service.enrichStatementAsync(stmtId);
        future.join();

        assertThat(service.getStatus(stmtId)).isEqualTo(EnrichmentStatus.NOT_STARTED);
    }

    @Test
    @DisplayName("enrichStatementAsync fetches receipts, matches, and saves items")
    void enrichStatementAsync_whenEnabled_enrichesAndMarksCompleted() {
        EmailAccountConfig account = new EmailAccountConfig(
                "Personal", "imap.gmail.com", 993, true, "test@gmail.com", "pass", List.of("SWIGGY"), 15, List.of("INBOX")
        );
        EmailEnrichmentConfig props = new EmailEnrichmentConfig(true, null, null, List.of(account));
        EnrichmentService service = new EnrichmentService(
                props, emailReader, matcher, itemRepository, transactionRepository, statementRepository
        );

        Long stmtId = 1L;
        statementRepository.saveStatement(Statement.builder()
                .id(stmtId)
                .reviewStatus(StatementReviewStatus.COMPLETED)
                .build());
        Long txnId = 10L;
        LocalDateTime now = LocalDateTime.now();

        transactionRepository.saveTransaction(NormalizedTransaction.builder()
                .id(txnId)
                .statementId(stmtId)
                .amount(290.0)
                .direction(TxnDirection.DEBIT)
                .counterparty("SWIGGY")
                .datetime(now)
                .rawTxn("raw")
                .build());

        emailReader.receiptsToReturn = List.of(OrderReceipt.builder()
                .platform("SWIGGY")
                .outletName("Truffles")
                .totalAmount(290.0)
                .orderDateTime(now)
                .items(List.of(
                        OrderReceiptItem.builder().itemName("Burger").totalPrice(210.0).build(),
                        OrderReceiptItem.builder().itemName("Fries").totalPrice(80.0).build()
                ))
                .build());

        CompletableFuture<Void> future = service.enrichStatementAsync(stmtId);
        future.join();

        assertThat(service.getStatus(stmtId)).isEqualTo(EnrichmentStatus.COMPLETED);
        Statement saved = statementRepository.findById(stmtId).orElseThrow();
        assertThat(saved.enrichmentStatus()).isEqualTo(EnrichmentStatus.COMPLETED);
        assertThat(saved.reviewStatus()).isEqualTo(StatementReviewStatus.COMPLETED);

        List<TransactionItem> items = itemRepository.findByTransactionId(txnId);
        assertThat(items).hasSize(2);
        assertThat(items.get(0).itemName()).isEqualTo("Burger");
        assertThat(items.get(1).itemName()).isEqualTo("Fries");
    }

    @Test
    @DisplayName("enrichStatementAsync records FAILED status if exception occurs")
    void enrichStatementAsync_whenException_marksFailed() {
        EmailAccountConfig account = new EmailAccountConfig(
                "Personal", "imap.gmail.com", 993, true, "test@gmail.com", "pass", List.of("SWIGGY"), 15, List.of("INBOX")
        );
        EmailEnrichmentConfig props = new EmailEnrichmentConfig(true, null, null, List.of(account));
        emailReader.throwException = true;
        EnrichmentService service = new EnrichmentService(
                props, emailReader, matcher, itemRepository, transactionRepository, statementRepository
        );

        Long stmtId = 1L;
        statementRepository.saveStatement(Statement.builder().id(stmtId).build());
        transactionRepository.saveTransaction(NormalizedTransaction.builder()
                .id(10L)
                .statementId(stmtId)
                .amount(100.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.now())
                .rawTxn("raw")
                .build());

        CompletableFuture<Void> future = service.enrichStatementAsync(stmtId);
        future.join();

        assertThat(service.getStatus(stmtId)).isEqualTo(EnrichmentStatus.FAILED);
        assertThat(service.getErrorMessage(stmtId)).contains("IMAP connection timeout");
    }

    @Test
    @DisplayName("enrichStatementAsync uses class-level default search window buffer (2 days before, 1 day after)")
    void enrichStatementAsync_usesDefaultSearchWindowBuffer() {
        EmailAccountConfig account = new EmailAccountConfig(
                "Personal", "imap.gmail.com", 993, true, "test@gmail.com", "pass", List.of("SWIGGY"), 15, List.of("INBOX")
        );
        EmailEnrichmentConfig props = new EmailEnrichmentConfig(true, null, null, List.of(account));
        EnrichmentService service = new EnrichmentService(
                props, emailReader, matcher, itemRepository, transactionRepository, statementRepository
        );

        Long stmtId = 1L;
        statementRepository.saveStatement(Statement.builder().id(stmtId).build());
        LocalDate txnDate = LocalDate.of(2026, 10, 15);
        transactionRepository.saveTransaction(NormalizedTransaction.builder()
                .id(10L)
                .statementId(stmtId)
                .amount(100.0)
                .direction(TxnDirection.DEBIT)
                .datetime(txnDate.atTime(12, 0))
                .build());

        service.enrichStatementAsync(stmtId).join();

        assertThat(emailReader.capturedStartDate).isEqualTo(txnDate.minusDays(EnrichmentService.DEFAULT_SEARCH_DAYS_BEFORE));
        assertThat(emailReader.capturedEndDate).isEqualTo(txnDate.plusDays(EnrichmentService.DEFAULT_SEARCH_DAYS_AFTER));
    }

    @Test
    @DisplayName("enrichStatementAsync persists readable cause-based error messages")
    void enrichStatementAsync_mapsThrowableCausesToClearErrorMessages() {
        EmailAccountConfig account = new EmailAccountConfig(
                "Personal", "imap.gmail.com", 993, true, "test@gmail.com", "pass", List.of("SWIGGY"), 15, List.of("INBOX")
        );
        EmailEnrichmentConfig props = new EmailEnrichmentConfig(true, null, null, List.of(account));
        EnrichmentService service = new EnrichmentService(
                props, emailReader, matcher, itemRepository, transactionRepository, statementRepository
        );

        Long stmtId = 1L;
        statementRepository.saveStatement(Statement.builder().id(stmtId).build());
        transactionRepository.saveTransaction(NormalizedTransaction.builder()
                .id(10L)
                .statementId(stmtId)
                .amount(100.0)
                .direction(TxnDirection.DEBIT)
                .datetime(LocalDateTime.now())
                .rawTxn("raw")
                .build());

        emailReader.customException = new RuntimeException("IMAP query failed", new SocketTimeoutException("Read timed out"));
        service.enrichStatementAsync(stmtId).join();
        assertThat(service.getErrorMessage(stmtId)).isEqualTo("Email connection timed out");

        emailReader.customException = new RuntimeException("IMAP query failed", new AuthenticationFailedException("Invalid credentials"));
        service.enrichStatementAsync(stmtId).join();
        assertThat(service.getErrorMessage(stmtId)).isEqualTo("Email authentication failed");

        emailReader.customException = new RuntimeException("IMAP query failed", new UnknownHostException("imap.unknown.com"));
        service.enrichStatementAsync(stmtId).join();
        assertThat(service.getErrorMessage(stmtId)).isEqualTo("Email server host not found");

        emailReader.customException = new RuntimeException("IMAP query failed", new ConnectException("Connection refused"));
        service.enrichStatementAsync(stmtId).join();
        assertThat(service.getErrorMessage(stmtId)).isEqualTo("Could not connect to email server");

        // Angus Mail wraps SocketTimeoutException into a MessagingException/ConnectionException message without a cause
        emailReader.customException = new RuntimeException(
                "IMAP query failed: * BYE Jakarta Mail Exception: java.net.SocketTimeoutException: Read timed out",
                new MessagingException("* BYE Jakarta Mail Exception: java.net.SocketTimeoutException: Read timed out")
        );
        service.enrichStatementAsync(stmtId).join();
        assertThat(service.getErrorMessage(stmtId)).isEqualTo("Email connection timed out");
    }

    @Test
    @DisplayName("getStatus detects stale IN_PROGRESS in DB when no background job is running")
    void getStatus_marksStaleInProgressAsFailedWhenNoActiveJob() {
        Long stmtId = 2L;
        statementRepository.saveStatement(Statement.builder()
                .id(stmtId)
                .enrichmentStatus(EnrichmentStatus.IN_PROGRESS)
                .build());

        EmailEnrichmentConfig props = new EmailEnrichmentConfig(true, null, null, Collections.emptyList());
        EnrichmentService service = new EnrichmentService(
                props, emailReader, matcher, itemRepository, transactionRepository, statementRepository
        );

        assertThat(service.getStatus(stmtId)).isEqualTo(EnrichmentStatus.FAILED);
        assertThat(service.getErrorMessage(stmtId)).isEqualTo("Previous enrichment was interrupted");
        Statement saved = statementRepository.findById(stmtId).orElseThrow();
        assertThat(saved.enrichmentStatus()).isEqualTo(EnrichmentStatus.FAILED);
    }

    @Test
    @DisplayName("dismissFailure records session acknowledgment without overwriting DB FAILED status")
    void dismissFailure_tracksSessionDismissalWhilePreservingFailedStatusInDb() {
        Long stmtId = 3L;
        statementRepository.saveStatement(Statement.builder()
                .id(stmtId)
                .enrichmentStatus(EnrichmentStatus.FAILED)
                .enrichmentError("Email connection timed out")
                .build());

        EmailEnrichmentConfig props = new EmailEnrichmentConfig(false, null, null, Collections.emptyList());
        EnrichmentService service = new EnrichmentService(
                props, emailReader, matcher, itemRepository, transactionRepository, statementRepository
        );

        assertThat(service.isFailureDismissed(stmtId)).isFalse();

        service.dismissFailure(stmtId);

        assertThat(service.isFailureDismissed(stmtId)).isTrue();
        assertThat(service.getStatus(stmtId)).isEqualTo(EnrichmentStatus.FAILED);
        Statement saved = statementRepository.findById(stmtId).orElseThrow();
        assertThat(saved.enrichmentStatus()).isEqualTo(EnrichmentStatus.FAILED);

        service.retryEnrichment(stmtId);
        assertThat(service.isFailureDismissed(stmtId)).isFalse();
    }

    private static class StubEmailReader extends ImapEmailReader {
        List<OrderReceipt> receiptsToReturn = Collections.emptyList();
        boolean throwException = false;
        RuntimeException customException = null;
        LocalDate capturedStartDate;
        LocalDate capturedEndDate;

        public StubEmailReader() {
            super(Collections.emptyList());
        }

        @Override
        public List<OrderReceipt> fetchReceipts(EmailAccountConfig account, LocalDate startDate, LocalDate endDate) {
            this.capturedStartDate = startDate;
            this.capturedEndDate = endDate;
            if (customException != null) {
                throw customException;
            }
            if (throwException) {
                throw new RuntimeException("IMAP connection timeout");
            }
            return receiptsToReturn;
        }
    }
}
