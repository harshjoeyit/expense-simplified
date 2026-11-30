package io.github.harshjoeyit.service;

import io.github.harshjoeyit.core.exception.InvalidMappingRule;
import io.github.harshjoeyit.core.exception.InvalidTransactionId;
import io.github.harshjoeyit.core.mapping.model.MappingRule;
import io.github.harshjoeyit.core.mapping.repository.MappingRuleRepository;
import io.github.harshjoeyit.core.model.NormalizedTransaction;
import io.github.harshjoeyit.core.model.SaveRule;
import io.github.harshjoeyit.core.model.Statement;
import io.github.harshjoeyit.core.model.StatementReviewStatus;
import io.github.harshjoeyit.core.model.TxnCategory;
import io.github.harshjoeyit.core.model.TxnReviewStatus;
import io.github.harshjoeyit.core.parse.model.TxnType;
import io.github.harshjoeyit.core.repository.StatementRepository;
import io.github.harshjoeyit.core.repository.TransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collections;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReviewServiceTest {

    @Mock
    private StatementRepository statementRepository;

    @Mock
    private TransactionRepository transactionRepository;

    @Mock
    private MappingRuleRepository mappingRuleRepository;

    @Mock
    private io.github.harshjoeyit.core.mapping.TransactionMapper transactionMapper;

    private ReviewService reviewService;

    @BeforeEach
    void setUp() {
        reviewService = new ReviewService(statementRepository, transactionRepository, mappingRuleRepository, transactionMapper);
    }

    @Test
    void findPendingReviewTransaction_nullStatementId_findsLatestAndReturnsTransactions() {
        // Arrange
        Long statementId = 1L;
        Statement statement = Statement.builder().id(statementId).build();
        NormalizedTransaction txn = NormalizedTransaction.builder()
                .statementId(statementId)
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        when(statementRepository.findLatest()).thenReturn(Optional.of(statement));
        when(transactionRepository.findPendingReviewTransactionsByStatementId(statementId))
                .thenReturn(List.of(txn));

        // Act
        List<NormalizedTransaction> result = reviewService.findPendingReviewTransaction(null);

        // Assert
        assertThat(result).containsExactly(txn);
        verify(statementRepository).findLatest();
        verify(transactionRepository).findPendingReviewTransactionsByStatementId(statementId);
    }

    @Test
    void findPendingReviewTransaction_withStatementId_findsByIdAndReturnsTransactions() {
        // Arrange
        Long statementId = 1L;
        Statement statement = Statement.builder().id(statementId).build();
        NormalizedTransaction txn = NormalizedTransaction.builder()
                .statementId(statementId)
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        when(statementRepository.findById(statementId)).thenReturn(Optional.of(statement));
        when(transactionRepository.findPendingReviewTransactionsByStatementId(statementId))
                .thenReturn(List.of(txn));

        // Act
        List<NormalizedTransaction> result = reviewService.findPendingReviewTransaction(statementId);

        // Assert
        assertThat(result).containsExactly(txn);
        verify(statementRepository).findById(statementId);
        verify(transactionRepository).findPendingReviewTransactionsByStatementId(statementId);
    }

    @Test
    void findPendingReviewTransaction_statementNotFound_throwsNoSuchElementException() {
        // Arrange
        Long statementId = 1L;
        when(statementRepository.findById(statementId)).thenReturn(Optional.empty());

        // Act & Assert
        assertThatThrownBy(() -> reviewService.findPendingReviewTransaction(statementId))
                .isInstanceOf(NoSuchElementException.class)
                .hasMessage("Statement not found");
    }

    @Test
    void findPendingReviewTransaction_latestStatementNotFound_throwsNoSuchElementException() {
        // Arrange
        when(statementRepository.findLatest()).thenReturn(Optional.empty());

        // Act & Assert
        assertThatThrownBy(() -> reviewService.findPendingReviewTransaction(null))
                .isInstanceOf(NoSuchElementException.class)
                .hasMessage("Statement not found");
    }

    @Test
    void findPendingReviewTransaction_noTransactionsFound_returnsEmpty() {
        // Arrange
        Long statementId = 1L;
        Statement statement = Statement.builder().id(statementId).build();

        when(statementRepository.findById(statementId)).thenReturn(Optional.of(statement));
        when(transactionRepository.findPendingReviewTransactionsByStatementId(statementId))
                .thenReturn(Collections.emptyList());

        // Act
        List<NormalizedTransaction> result = reviewService.findPendingReviewTransaction(statementId);

        // Assert
        assertThat(result).isEmpty();
    }

    // Tests for resolveTransaction

    @Test
    void resolveTransaction_transactionFound_updatesOnlyProvidedFields() {
        // Arrange
        Long txnId = 10L;
        Long statementId = 1L;
        NormalizedTransaction txn = NormalizedTransaction.builder()
                .statementId(statementId)
                .category(TxnCategory.FOOD)
                .type(TxnType.PURCHASE)
                .reviewRemarks("Existing remark")
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        when(transactionRepository.findById(txnId)).thenReturn(Optional.of(txn));
        when(transactionRepository.findPendingReviewTransactionsByStatementId(statementId))
                .thenReturn(List.of(NormalizedTransaction.builder().build()));

        // Act
        reviewService.resolveTransaction(txnId, null, TxnCategory.SHOPPING, "   ", null);

        // Assert
        assertThat(txn.getCategory()).isEqualTo(TxnCategory.SHOPPING);
        assertThat(txn.getType()).isEqualTo(TxnType.PURCHASE);
        assertThat(txn.getReviewRemarks()).isEqualTo("Existing remark");
        assertThat(txn.getReviewStatus()).isEqualTo(TxnReviewStatus.MANUAL_REVIEWED);

        verify(transactionRepository).saveTransaction(txn);
        // No rule saved and statement review status not updated
        verifyNoInteractions(mappingRuleRepository);
        verifyNoInteractions(statementRepository);
    }

    @Test
    void resolveTransaction_saveRule_updatesTransactionAndSavesRule() {
        // Arrange
        Long txnId = 10L;
        Long statementId = 1L;
        NormalizedTransaction txn = NormalizedTransaction.builder()
                .counterpartyId("CP-123")
                .statementId(statementId)
                .category(TxnCategory.FOOD)
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        SaveRule saveRule = SaveRule.builder()
                .saveRuleByType(SaveRule.SaveRuleByType.COUNTERPARTY_ID)
                .id("CP-123")
                .autoReview(true)
                .build();

        when(transactionRepository.findById(txnId)).thenReturn(Optional.of(txn));
        when(transactionRepository.findPendingReviewTransactionsByStatementId(statementId))
                .thenReturn(List.of(NormalizedTransaction.builder().build()));

        // Act
        reviewService.resolveTransaction(txnId, TxnType.PURCHASE, TxnCategory.UTILITIES,
                "Electricity bill", saveRule);

        // Assert
        assertThat(txn.getCategory()).isEqualTo(TxnCategory.UTILITIES);
        assertThat(txn.getType()).isEqualTo(TxnType.PURCHASE);
        assertThat(txn.getReviewRemarks()).isEqualTo("Electricity bill");
        assertThat(txn.getReviewStatus()).isEqualTo(TxnReviewStatus.MANUAL_REVIEWED);

        verify(transactionRepository).saveTransaction(txn);

        MappingRule expectedRule = MappingRule.builder()
                .txnCategory(TxnCategory.UTILITIES)
                .txnType(TxnType.PURCHASE)
                .autoReview(true)
                .build();
        verify(mappingRuleRepository).saveByCounterpartyId("CP-123", expectedRule, false);
    }

    @Test
    void resolveTransaction_incompleteSaveRule_throwsInvalidMappingRuleException() {
        // Arrange
        Long txnId = 10L;
        NormalizedTransaction txn = NormalizedTransaction.builder()
                .counterpartyId("CP-123")
                .statementId(1L)
                .category(TxnCategory.FOOD)
                .type(TxnType.PURCHASE)
                .build();

        when(transactionRepository.findById(txnId)).thenReturn(Optional.of(txn));

        SaveRule incompleteSaveRule = SaveRule.builder()
                .saveRuleByType(SaveRule.SaveRuleByType.COUNTERPARTY_ID)
                .id("")
                .autoReview(true)
                .build();

        // Act & Assert
        assertThatThrownBy(() -> reviewService.resolveTransaction(txnId, TxnType.PURCHASE, TxnCategory.SHOPPING, "remark", incompleteSaveRule))
                .isInstanceOf(InvalidMappingRule.class)
                .hasMessageStartingWith("Save rule is incomplete. Type and ID are required:");

        verifyNoInteractions(mappingRuleRepository);
        verifyNoInteractions(statementRepository);
    }

    @Test
    void saveRule_byCounterpartyName_savesSuccessfully() {
        SaveRule saveRule = SaveRule.builder()
                .saveRuleByType(SaveRule.SaveRuleByType.COUNTERPARTY_NAME)
                .id("Amazon")
                .autoReview(true)
                .build();

        reviewService.saveRule(saveRule, TxnType.PURCHASE, TxnCategory.SHOPPING);

        MappingRule expectedRule = MappingRule.builder()
                .txnType(TxnType.PURCHASE)
                .txnCategory(TxnCategory.SHOPPING)
                .autoReview(true)
                .build();
        verify(mappingRuleRepository).saveByCounterpartyName("Amazon", expectedRule, false);
    }

    @Test
    void saveRule_byCounterpartyNameWithOverwrite_savesSuccessfully() {
        SaveRule saveRule = SaveRule.builder()
                .saveRuleByType(SaveRule.SaveRuleByType.COUNTERPARTY_NAME)
                .id("Amazon")
                .autoReview(true)
                .build();

        reviewService.saveRule(saveRule, TxnType.PURCHASE, TxnCategory.SHOPPING, true);

        MappingRule expectedRule = MappingRule.builder()
                .txnType(TxnType.PURCHASE)
                .txnCategory(TxnCategory.SHOPPING)
                .autoReview(true)
                .build();
        verify(mappingRuleRepository).saveByCounterpartyName("Amazon", expectedRule, true);
    }

    @Test
    void saveRule_byCounterpartyId_savesSuccessfully() {
        SaveRule saveRule = SaveRule.builder()
                .saveRuleByType(SaveRule.SaveRuleByType.COUNTERPARTY_ID)
                .id("CP-456")
                .autoReview(true)
                .build();

        reviewService.saveRule(saveRule, TxnType.PURCHASE, TxnCategory.UTILITIES);

        MappingRule expectedRule = MappingRule.builder()
                .txnType(TxnType.PURCHASE)
                .txnCategory(TxnCategory.UTILITIES)
                .autoReview(true)
                .build();
        verify(mappingRuleRepository).saveByCounterpartyId("CP-456", expectedRule, false);
    }

    @Test
    void saveRule_nullSaveRule_throwsInvalidMappingRule() {
        assertThatThrownBy(() -> reviewService.saveRule(null, TxnType.PURCHASE, TxnCategory.SHOPPING))
                .isInstanceOf(InvalidMappingRule.class)
                .hasMessage("Save rule cannot be null");
    }

    @Test
    void findExistingRule_whenRuleExistsByCounterpartyId_returnsMatch() {
        MappingRule rule = MappingRule.builder()
                .txnType(TxnType.PURCHASE)
                .txnCategory(TxnCategory.SHOPPING)
                .autoReview(true)
                .build();

        when(mappingRuleRepository.findByCounterpartyId("CP-123")).thenReturn(Optional.of(rule));

        Optional<ReviewService.ExistingRuleMatch> match = reviewService.findExistingRule("CP-123", "Merchant");

        assertThat(match).isPresent();
        assertThat(match.get().matchType()).isEqualTo(SaveRule.SaveRuleByType.COUNTERPARTY_ID);
        assertThat(match.get().matchKey()).isEqualTo("CP-123");
        assertThat(match.get().rule()).isEqualTo(rule);
    }

    @Test
    void findExistingRule_whenRuleExistsByCounterpartyName_returnsMatch() {
        MappingRule rule = MappingRule.builder()
                .txnType(TxnType.PURCHASE)
                .txnCategory(TxnCategory.SHOPPING)
                .autoReview(true)
                .build();

        when(mappingRuleRepository.findByCounterpartyName("Amazon")).thenReturn(Optional.of(rule));

        Optional<ReviewService.ExistingRuleMatch> match = reviewService.findExistingRule(null, "Amazon");

        assertThat(match).isPresent();
        assertThat(match.get().matchType()).isEqualTo(SaveRule.SaveRuleByType.COUNTERPARTY_NAME);
        assertThat(match.get().matchKey()).isEqualTo("Amazon");
        assertThat(match.get().rule()).isEqualTo(rule);
    }

    @Test
    void findExistingRule_whenNoRuleExists_returnsEmpty() {
        when(mappingRuleRepository.findByCounterpartyId("CP-999")).thenReturn(Optional.empty());
        when(mappingRuleRepository.findByCounterpartyName("Unknown")).thenReturn(Optional.empty());

        Optional<ReviewService.ExistingRuleMatch> match = reviewService.findExistingRule("CP-999", "Unknown");

        assertThat(match).isEmpty();
    }

    @Test
    void findExistingRule_nullAndBlankInputs_returnsEmpty() {
        assertThat(reviewService.findExistingRule((String) null, null)).isEmpty();
        assertThat(reviewService.findExistingRule("   ", "  ")).isEmpty();
        assertThat(reviewService.findExistingRule((NormalizedTransaction) null)).isEmpty();
    }

    @Test
    void findExistingRule_withTransactionObject_delegatesCorrectly() {
        NormalizedTransaction txn = NormalizedTransaction.builder()
                .counterpartyId("CP-123")
                .counterparty("Merchant")
                .build();

        MappingRule rule = MappingRule.builder()
                .txnType(TxnType.PURCHASE)
                .txnCategory(TxnCategory.SHOPPING)
                .autoReview(true)
                .build();

        when(mappingRuleRepository.findByCounterpartyId("CP-123")).thenReturn(Optional.of(rule));

        Optional<ReviewService.ExistingRuleMatch> match = reviewService.findExistingRule(txn);
        assertThat(match).isPresent();
        assertThat(match.get().matchKey()).isEqualTo("CP-123");
    }

    @Test
    void resolveTransaction_lastReviewedTransaction_updatesStatementAsReviewComplete() {
        // Arrange
        Long txnId = 10L;
        Long statementId = 1L;
        NormalizedTransaction txn = NormalizedTransaction.builder()
                .statementId(statementId)
                .category(TxnCategory.FOOD)
                .type(TxnType.PURCHASE)
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();
        Statement statement = Statement.builder()
                .id(statementId)
                .reviewStatus(StatementReviewStatus.PENDING_REVIEW)
                .build();

        when(transactionRepository.findById(txnId)).thenReturn(Optional.of(txn));
        when(transactionRepository.findPendingReviewTransactionsByStatementId(statementId))
                .thenReturn(Collections.emptyList());
        when(statementRepository.findById(statementId)).thenReturn(Optional.of(statement));

        // Act
        reviewService.resolveTransaction(txnId, TxnType.PURCHASE, TxnCategory.SHOPPING, "Reviewed", null);

        // Assert
        verify(transactionRepository).saveTransaction(txn);
        verify(statementRepository).findById(statementId);

        ArgumentCaptor<Statement> statementCaptor = ArgumentCaptor.forClass(Statement.class);
        verify(statementRepository).saveStatement(statementCaptor.capture());
        Statement savedStatement = statementCaptor.getValue();
        // review status should be complete for the statement
        assertThat(savedStatement.id()).isEqualTo(statementId);
        assertThat(savedStatement.reviewStatus()).isEqualTo(StatementReviewStatus.COMPLETED);
    }

    @Test
    void resolveTransaction_moreTransactionToBeReviewed_doesNoUpdateStatementAsReviewComplete() {
        // Arrange
        Long txnId = 10L;
        Long statementId = 1L;
        NormalizedTransaction txn = NormalizedTransaction.builder()
                .statementId(statementId)
                .category(TxnCategory.FOOD)
                .type(TxnType.PURCHASE)
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();
        NormalizedTransaction remainingTxn = NormalizedTransaction.builder()
                .statementId(statementId)
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        when(transactionRepository.findById(txnId)).thenReturn(Optional.of(txn));
        when(transactionRepository.findPendingReviewTransactionsByStatementId(statementId))
                .thenReturn(List.of(remainingTxn));

        // Act
        reviewService.resolveTransaction(txnId, TxnType.PURCHASE, TxnCategory.SHOPPING, "Reviewed", null);

        // Assert
        verify(transactionRepository).saveTransaction(txn);
        verifyNoInteractions(statementRepository);
    }

    @Test
    void resolveTransaction_noTransactionFound_throwsInvalidTransactionIdException() {
        // Arrange
        Long txnId = 10L;
        when(transactionRepository.findById(txnId)).thenReturn(Optional.empty());

        // Act & Assert
        assertThatThrownBy(() -> reviewService.resolveTransaction(txnId, TxnType.PURCHASE, TxnCategory.FOOD, "Remark", null))
                .isInstanceOf(InvalidTransactionId.class)
                .hasMessage("transaction" + txnId + " not found");

        // Assert
        verify(transactionRepository, never()).saveTransaction(any());
        verifyNoInteractions(statementRepository);
        verifyNoInteractions(mappingRuleRepository);
    }

    @Test
    void getTransaction_whenFound_returnsTransaction() {
        Long txnId = 10L;
        NormalizedTransaction txn = NormalizedTransaction.builder().id(txnId).build();
        when(transactionRepository.findById(txnId)).thenReturn(Optional.of(txn));

        Optional<NormalizedTransaction> result = reviewService.getTransaction(txnId);

        assertThat(result).isPresent().contains(txn);
        verify(transactionRepository).findById(txnId);
    }

    @Test
    void getTransaction_whenNotFound_returnsEmpty() {
        Long txnId = 10L;
        when(transactionRepository.findById(txnId)).thenReturn(Optional.empty());

        Optional<NormalizedTransaction> result = reviewService.getTransaction(txnId);

        assertThat(result).isEmpty();
    }

    @Test
    void getTransaction_nullId_returnsEmptyWithoutQueryingRepository() {
        Optional<NormalizedTransaction> result = reviewService.getTransaction(null);

        assertThat(result).isEmpty();
        verifyNoInteractions(transactionRepository);
    }

    @Test
    void saveRuleAndAutoResolve_savesRuleResolvesCurrentTxnAndBatchResolvesMatchingPendingTxns() {
        Long currentTxnId = 1L;
        Long matchingTxnId = 2L;
        Long nonMatchingTxnId = 3L;
        Long statementId = 100L;

        NormalizedTransaction currentTxn = NormalizedTransaction.builder()
                .id(currentTxnId)
                .statementId(statementId)
                .counterpartyId("swiggy@upi")
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        NormalizedTransaction matchingTxn = NormalizedTransaction.builder()
                .id(matchingTxnId)
                .statementId(statementId)
                .counterpartyId("swiggy@upi")
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        NormalizedTransaction nonMatchingTxn = NormalizedTransaction.builder()
                .id(nonMatchingTxnId)
                .statementId(statementId)
                .counterpartyId("uber@upi")
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        when(transactionRepository.findById(currentTxnId)).thenReturn(Optional.of(currentTxn));
        when(transactionRepository.findPendingReviewTransactionsByStatementId(statementId))
                .thenReturn(List.of(currentTxn, matchingTxn, nonMatchingTxn))
                .thenReturn(List.of(nonMatchingTxn)); // second call for statement completion check

        SaveRule saveRule = SaveRule.builder()
                .saveRuleByType(SaveRule.SaveRuleByType.COUNTERPARTY_ID)
                .id("swiggy@upi")
                .autoReview(true)
                .build();

        int otherResolved = reviewService.saveRuleAndAutoResolve(currentTxnId, saveRule, TxnType.PURCHASE, TxnCategory.FOOD, false);

        assertThat(otherResolved).isEqualTo(1);
        assertThat(currentTxn.getReviewStatus()).isEqualTo(TxnReviewStatus.MANUAL_REVIEWED);
        assertThat(currentTxn.getType()).isEqualTo(TxnType.PURCHASE);
        assertThat(currentTxn.getCategory()).isEqualTo(TxnCategory.FOOD);

        assertThat(matchingTxn.getReviewStatus()).isEqualTo(TxnReviewStatus.AUTO_REVIEWED);
        assertThat(matchingTxn.getType()).isEqualTo(TxnType.PURCHASE);
        assertThat(matchingTxn.getCategory()).isEqualTo(TxnCategory.FOOD);

        assertThat(nonMatchingTxn.getReviewStatus()).isEqualTo(TxnReviewStatus.PENDING);

        verify(mappingRuleRepository).saveByCounterpartyId(eq("swiggy@upi"), any(MappingRule.class), eq(false));
        verify(transactionRepository).saveTransaction(currentTxn);
        verify(transactionRepository).saveTransaction(matchingTxn);
    }

    @Test
    void saveRuleAndAutoResolve_whenAutoReviewFalse_preCategorizesMatchingPendingTxnsWithoutAutoResolving() {
        Long currentTxnId = 1L;
        Long matchingTxnId = 2L;
        Long statementId = 100L;

        NormalizedTransaction currentTxn = NormalizedTransaction.builder()
                .id(currentTxnId)
                .statementId(statementId)
                .counterpartyId("swiggy@upi")
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        NormalizedTransaction matchingTxn = NormalizedTransaction.builder()
                .id(matchingTxnId)
                .statementId(statementId)
                .counterpartyId("swiggy@upi")
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        when(transactionRepository.findById(currentTxnId)).thenReturn(Optional.of(currentTxn));
        when(transactionRepository.findPendingReviewTransactionsByStatementId(statementId))
                .thenReturn(List.of(currentTxn, matchingTxn))
                .thenReturn(List.of(matchingTxn));

        SaveRule saveRule = SaveRule.builder()
                .saveRuleByType(SaveRule.SaveRuleByType.COUNTERPARTY_ID)
                .id("swiggy@upi")
                .autoReview(false)
                .build();

        int otherResolved = reviewService.saveRuleAndAutoResolve(currentTxnId, saveRule, TxnType.PURCHASE, TxnCategory.FOOD, false);

        assertThat(otherResolved).isZero();
        assertThat(currentTxn.getReviewStatus()).isEqualTo(TxnReviewStatus.MANUAL_REVIEWED);
        assertThat(matchingTxn.getReviewStatus()).isEqualTo(TxnReviewStatus.PENDING);
        assertThat(matchingTxn.getType()).isEqualTo(TxnType.PURCHASE);
        assertThat(matchingTxn.getCategory()).isEqualTo(TxnCategory.FOOD);

        ArgumentCaptor<MappingRule> ruleCaptor = ArgumentCaptor.forClass(MappingRule.class);
        verify(mappingRuleRepository).saveByCounterpartyId(eq("swiggy@upi"), ruleCaptor.capture(), eq(false));
        assertThat(ruleCaptor.getValue().autoReview()).isFalse();
        verify(transactionRepository).saveTransaction(matchingTxn);
    }

    @Test
    void autoResolvePendingTransactionsWithRules_whenMatchingAutoReviewRules_resolvesAndSavesTxns() {
        Long statementId = 200L;
        NormalizedTransaction pending1 = NormalizedTransaction.builder()
                .id(1L)
                .statementId(statementId)
                .counterpartyId("zomato@upi")
                .reviewStatus(TxnReviewStatus.PENDING)
                .build();

        NormalizedTransaction enriched1 = pending1.toBuilder()
                .type(TxnType.PURCHASE)
                .category(TxnCategory.FOOD)
                .reviewStatus(TxnReviewStatus.AUTO_REVIEWED)
                .build();

        when(transactionRepository.findPendingReviewTransactionsByStatementId(statementId))
                .thenReturn(List.of(pending1))
                .thenReturn(Collections.emptyList());

        when(transactionMapper.enrich(List.of(pending1))).thenReturn(List.of(enriched1));

        Statement statement = Statement.builder().id(statementId).reviewStatus(StatementReviewStatus.PENDING_REVIEW).build();
        when(statementRepository.findById(statementId)).thenReturn(Optional.of(statement));

        int resolved = reviewService.autoResolvePendingTransactionsWithRules(statementId);

        assertThat(resolved).isEqualTo(1);
        verify(transactionRepository).saveTransaction(enriched1);
        verify(statementRepository).saveStatement(any(Statement.class));
    }
}
