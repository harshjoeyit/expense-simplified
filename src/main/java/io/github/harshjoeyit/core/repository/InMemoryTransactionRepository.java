package io.github.harshjoeyit.core.repository;

import io.github.harshjoeyit.core.model.NormalizedTransaction;
import io.github.harshjoeyit.core.model.TxnReviewStatus;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

@Slf4j
@Repository
@ConditionalOnProperty(name = "app.persistence", havingValue = "in-memory")
public class InMemoryTransactionRepository implements TransactionRepository {

    private final Map<Long, NormalizedTransaction> transactions = new ConcurrentHashMap<>();
    private final AtomicLong idSequence = new AtomicLong(0);

    @Override
    public Optional<NormalizedTransaction> findById(Long id) {
        if (id == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(transactions.get(id));
    }

    @Override
    public List<NormalizedTransaction> findByStatementId(Long statementId) {
        return transactions.values()
                .stream()
                .filter(transaction -> Objects.equals(transaction.getStatementId(), statementId))
                .toList();
    }

    @Override
    public List<NormalizedTransaction> findPendingReviewTransactionsByStatementId(Long statementId) {
        List<NormalizedTransaction> pending = transactions.values()
                .stream()
                .filter(transaction -> Objects.equals(transaction.getStatementId(), statementId)
                        && transaction.getReviewStatus() == TxnReviewStatus.PENDING)
                .sorted(Comparator.comparing(NormalizedTransaction::getDatetime))
                .toList();

        log.debug("found {} pending review transactions for statement: {}", pending.size(), statementId);

        return pending;
    }

    @Override
    public List<NormalizedTransaction> findReviewedTransactionsByStatementId(Long statementId) {
        List<NormalizedTransaction> pending = transactions.values()
                .stream()
                .filter(transaction -> Objects.equals(transaction.getStatementId(), statementId)
                        && (transaction.getReviewStatus().equals(TxnReviewStatus.AUTO_REVIEWED)
                            || transaction.getReviewStatus().equals(TxnReviewStatus.MANUAL_REVIEWED)))
                .sorted(Comparator.comparing(NormalizedTransaction::getDatetime))
                .toList();

        log.debug("found {} reviewed transactions for statement: {}", pending.size(), statementId);

        return pending;
    }

    @Override
    public List<NormalizedTransaction> findByDateRange(LocalDateTime start, LocalDateTime end) {
        if (start == null || end == null) {
            return List.of();
        }
        return transactions.values()
                .stream()
                .filter(t -> t.getDatetime() != null
                        && !t.getDatetime().isBefore(start)
                        && t.getDatetime().isBefore(end))
                .sorted(Comparator.comparing(NormalizedTransaction::getDatetime))
                .toList();
    }

    @Override
    public List<NormalizedTransaction> findByStatementIdAndDateRange(Long statementId, LocalDateTime start, LocalDateTime end) {
        if (statementId == null || start == null || end == null) {
            return List.of();
        }
        return transactions.values()
                .stream()
                .filter(t -> statementId.equals(t.getStatementId())
                        && t.getDatetime() != null
                        && !t.getDatetime().isBefore(start)
                        && t.getDatetime().isBefore(end))
                .sorted(Comparator.comparing(NormalizedTransaction::getDatetime))
                .toList();
    }

    @Override
    public void saveTransaction(NormalizedTransaction transaction) {
        if (transaction == null) {
            log.warn("Cannot save a null transaction");
            return;
        }

        if (transaction.getId() == null) {
            transaction.setId(idSequence.incrementAndGet());
        }

        LocalDateTime now = LocalDateTime.now();
        NormalizedTransaction existing = transactions.get(transaction.getId());

        if (existing == null) {
            if (transaction.getCreatedAt() == null) {
                transaction.setCreatedAt(now);
            }
            if (transaction.getUpdatedAt() == null) {
                transaction.setUpdatedAt(now);
            }
            transactions.put(transaction.getId(), transaction);
        } else {
            transaction.setCreatedAt(existing.getCreatedAt());
            transaction.setUpdatedAt(now);
            transactions.put(transaction.getId(), transaction);
        }
        log.debug("updated transaction: {}", transaction.getId());
    }
}
