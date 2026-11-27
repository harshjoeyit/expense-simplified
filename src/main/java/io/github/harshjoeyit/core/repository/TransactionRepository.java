package io.github.harshjoeyit.core.repository;

import io.github.harshjoeyit.core.model.NormalizedTransaction;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface TransactionRepository {
    Optional<NormalizedTransaction> findById(Long id);
    List<NormalizedTransaction> findByStatementId(Long statementId);
    List<NormalizedTransaction> findPendingReviewTransactionsByStatementId(Long statementId);
    List<NormalizedTransaction> findReviewedTransactionsByStatementId(Long statementId);
    /**
     * Finds transactions within the specified date range.
     * @param start start of range (inclusive)
     * @param end end of range (exclusive)
     */
    List<NormalizedTransaction> findByDateRange(LocalDateTime start, LocalDateTime end);

    /**
     * Finds transactions for a statement within the specified date range.
     * @param statementId statement ID
     * @param start start of range (inclusive)
     * @param end end of range (exclusive)
     */
    List<NormalizedTransaction> findByStatementIdAndDateRange(Long statementId, LocalDateTime start, LocalDateTime end);

    void saveTransaction(NormalizedTransaction transaction);

    default void saveTransactions(List<NormalizedTransaction> transactions) {
        if (transactions != null) {
            transactions.forEach(this::saveTransaction);
        }
    }
}
