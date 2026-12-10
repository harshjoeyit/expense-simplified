package io.github.harshjoeyit.service;

import io.github.harshjoeyit.core.exception.InvalidMappingRule;
import io.github.harshjoeyit.core.exception.InvalidStatementId;
import io.github.harshjoeyit.core.exception.InvalidTransactionId;
import io.github.harshjoeyit.core.mapping.TransactionMapper;
import io.github.harshjoeyit.core.mapping.model.MappingRule;
import io.github.harshjoeyit.core.mapping.model.SaveRule;
import io.github.harshjoeyit.core.mapping.repository.MappingRuleRepository;
import io.github.harshjoeyit.core.model.*;
import io.github.harshjoeyit.core.model.TxnType;
import io.github.harshjoeyit.core.repository.StatementRepository;
import io.github.harshjoeyit.core.repository.TransactionRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;

@Slf4j
@Service
public class ReviewService {

    private final StatementRepository statementRepository;
    private final TransactionRepository transactionRepository;
    private final MappingRuleRepository mappingRuleRepository;
    private final TransactionMapper transactionMapper;

    public ReviewService (StatementRepository statementRepository,
                          TransactionRepository transactionRepository,
                          MappingRuleRepository mappingRuleRepository,
                          TransactionMapper transactionMapper) {
        this.statementRepository = statementRepository;
        this.transactionRepository = transactionRepository;
        this.mappingRuleRepository = mappingRuleRepository;
        this.transactionMapper = transactionMapper;
    }

    public Optional<Statement> findStatementOrDefaultToLatest(Long statementId) {
        if (statementId == null) {
            return statementRepository.findLatest();
        }
        return statementRepository.findById(statementId);
    }

    public List<NormalizedTransaction> findPendingReviewTransaction(Long statementId) throws NoSuchElementException {
        Statement st = findStatementOrDefaultToLatest(statementId)
                .orElseThrow(() -> new NoSuchElementException("Statement not found"));

        return transactionRepository.findPendingReviewTransactionsByStatementId(st.id());
    }

    /**
     * Re-evaluates pending transactions for the statement against latest mapping rules.
     * If any transactions match rules marked for auto-review, they are resolved as AUTO_REVIEWED and saved.
     *
     * @param statementId statement ID to enrich
     * @return count of newly auto-resolved transactions
     */
    public int autoResolvePendingTransactionsWithRules(Long statementId) {
        if (statementId == null) {
            return 0;
        }
        List<NormalizedTransaction> pendingTxns = transactionRepository.findPendingReviewTransactionsByStatementId(statementId);
        if (pendingTxns.isEmpty()) {
            return 0;
        }

        List<NormalizedTransaction> enriched = transactionMapper.enrich(pendingTxns);
        int autoResolvedCount = 0;

        for (NormalizedTransaction txn : enriched) {
            if (txn.getReviewStatus() == TxnReviewStatus.AUTO_REVIEWED) {
                transactionRepository.saveTransaction(txn);
                autoResolvedCount++;
            }
        }

        if (autoResolvedCount > 0 && transactionRepository.findPendingReviewTransactionsByStatementId(statementId).isEmpty()) {
            try {
                markStatementAsReviewComplete(statementId);
            } catch (InvalidStatementId e) {
                log.warn("Failed to mark statement {} as complete: {}", statementId, e.getMessage());
            }
        }

        return autoResolvedCount;
    }

    public Optional<NormalizedTransaction> getTransaction(Long txnId) {
        if (txnId == null) {
            return Optional.empty();
        }
        return transactionRepository.findById(txnId);
    }

    // Updates the transaction with provided inputs
    public void resolveTransaction(Long txnId, TxnType txnType, TxnCategory txnCategory, String reviewRemark,
                                   SaveRule saveRule) throws InvalidTransactionId, InvalidStatementId, UnsupportedOperationException {
        if (txnId == null) {
            throw new InvalidTransactionId("transaction Id cannot be null");
        }

        NormalizedTransaction transaction = transactionRepository
                .findById(txnId)
                .orElseThrow(() -> new InvalidTransactionId("transaction" + txnId + " not found"));

        if (txnCategory != null && txnCategory != transaction.getCategory()) {
            log.debug("updating category from {} to {}", transaction.getCategory(), txnCategory);
            transaction.setCategory(txnCategory);
        }
        if (txnType != null && txnType != transaction.getType()) {
            log.debug("updating type from {} to {}", transaction.getType(), txnType);
            transaction.setType(txnType);
        }
        if (reviewRemark != null && !reviewRemark.isBlank()) {
         log.debug("adding review remarks: {}", reviewRemark);
         transaction.setReviewRemarks(reviewRemark);
        }
        transaction.setReviewStatus(TxnReviewStatus.MANUAL_REVIEWED);

        // Save updated transaction
        transactionRepository.saveTransaction(transaction);

        // Save rule
        if (saveRule != null) {
            saveRule(saveRule, transaction.getType(), transaction.getCategory());
        }

        // Mark statement as review completed when no transaction remain to be reviewed
        if (transactionRepository.findPendingReviewTransactionsByStatementId(
             transaction.getStatementId()).isEmpty()) {
            markStatementAsReviewComplete(transaction.getStatementId());
        }
    }

    // Save rule to mapping repository
    public void saveRule(SaveRule saveRule, TxnType txnType, TxnCategory txnCategory) throws UnsupportedOperationException {
        saveRule(saveRule, txnType, txnCategory, false);
    }

    public void saveRule(SaveRule saveRule, TxnType txnType, TxnCategory txnCategory, boolean overwrite) throws UnsupportedOperationException {

        if (saveRule == null) {
            log.error("Save rule cannot be null");
            throw new InvalidMappingRule("Save rule cannot be null");
        }

        if (saveRule.getSaveRuleByType() == null || saveRule.getId() == null || saveRule.getId().isBlank()) {
            log.error("Save rule is incomplete. Type and ID are required: {}", saveRule);
            throw new InvalidMappingRule("Save rule is incomplete. Type and ID are required:" + saveRule);
        }

        MappingRule mappingRule = MappingRule.builder()
                .txnType(txnType)
                .txnCategory(txnCategory)
                .autoReview(saveRule.isAutoReview())
                .build();

        switch (saveRule.getSaveRuleByType()) {
            case COUNTERPARTY_ID -> mappingRuleRepository.saveByCounterpartyId(saveRule.getId(), mappingRule, overwrite);
            case COUNTERPARTY_NAME -> mappingRuleRepository.saveByCounterpartyName(saveRule.getId(), mappingRule, overwrite);
            default -> throw new UnsupportedOperationException(
                    "Unsupported rule type" + saveRule.getSaveRuleByType()
            );
        }
    }

    /**
     * Saves a rule, resolves the current transaction as MANUAL_REVIEWED, and batch auto-resolves
     * all other pending transactions in the statement that match this newly saved rule.
     *
     * @return count of other pending transactions in the statement that were auto-resolved
     */
    public int saveRuleAndAutoResolve(Long currentTxnId, SaveRule saveRule, TxnType txnType, TxnCategory txnCategory, boolean overwrite)
            throws InvalidTransactionId, InvalidStatementId, UnsupportedOperationException {

        // 1. Save rule
        saveRule(saveRule, txnType, txnCategory, overwrite);

        // 2. Resolve current transaction as manual reviewed
        NormalizedTransaction currentTxn = transactionRepository.findById(currentTxnId)
                .orElseThrow(() -> new InvalidTransactionId("Transaction " + currentTxnId + " not found"));

        currentTxn.setType(txnType);
        currentTxn.setCategory(txnCategory);
        currentTxn.setReviewStatus(TxnReviewStatus.MANUAL_REVIEWED);
        transactionRepository.saveTransaction(currentTxn);

        Long statementId = currentTxn.getStatementId();

        // 3. Batch auto-resolve other pending transactions in this statement matching the rule
        int otherAutoResolvedCount = 0;
        List<NormalizedTransaction> pendingTxns = transactionRepository.findPendingReviewTransactionsByStatementId(statementId);

        for (NormalizedTransaction pendingTxn : pendingTxns) {
            if (Objects.equals(pendingTxn.getId(), currentTxnId)) {
                continue;
            }

            boolean matches = switch (saveRule.getSaveRuleByType()) {
                case COUNTERPARTY_ID -> Objects.equals(pendingTxn.getCounterpartyId(), saveRule.getId());
                case COUNTERPARTY_NAME -> Objects.equals(pendingTxn.getCounterparty(), saveRule.getId());
            };

            if (matches) {
                pendingTxn.setType(txnType);
                pendingTxn.setCategory(txnCategory);
                if (saveRule.isAutoReview()) {
                    pendingTxn.setReviewStatus(TxnReviewStatus.AUTO_REVIEWED);
                    otherAutoResolvedCount++;
                }
                transactionRepository.saveTransaction(pendingTxn);
            }
        }

        // 4. Mark statement complete if no pending transactions remain
        if (transactionRepository.findPendingReviewTransactionsByStatementId(statementId).isEmpty()) {
            markStatementAsReviewComplete(statementId);
        }

        return otherAutoResolvedCount;
    }

    // Save statement with review status as completed
    private void markStatementAsReviewComplete(Long statementId) throws InvalidStatementId {
        statementRepository.findById(statementId).orElseThrow(
                () -> new InvalidStatementId("Invalid Id: " + statementId)
        );
        statementRepository.updateReviewStatus(statementId, StatementReviewStatus.COMPLETED);
    }

    public record ExistingRuleMatch(
            SaveRule.SaveRuleByType matchType,
            String matchKey,
            MappingRule rule
    ) {}

    public Optional<ExistingRuleMatch> findExistingRule(String counterpartyId, String counterpartyName) {
        if (counterpartyId != null && !counterpartyId.isBlank()) {
            Optional<MappingRule> rule = mappingRuleRepository.findByCounterpartyId(counterpartyId);
            if (rule.isPresent()) {
                return Optional.of(new ExistingRuleMatch(
                        SaveRule.SaveRuleByType.COUNTERPARTY_ID,
                        counterpartyId,
                        rule.get()
                ));
            }
        }
        if (counterpartyName != null && !counterpartyName.isBlank()) {
            Optional<MappingRule> rule = mappingRuleRepository.findByCounterpartyName(counterpartyName);
            if (rule.isPresent()) {
                return Optional.of(new ExistingRuleMatch(
                        SaveRule.SaveRuleByType.COUNTERPARTY_NAME,
                        counterpartyName,
                        rule.get()
                ));
            }
        }
        return Optional.empty();
    }

    public Optional<ExistingRuleMatch> findExistingRule(NormalizedTransaction txn) {
        return txn != null
                ? findExistingRule(txn.getCounterpartyId(), txn.getCounterparty())
                : Optional.empty();
    }
}

