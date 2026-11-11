package io.github.harshjoeyit.split.repository;

import io.github.harshjoeyit.split.model.TransactionSplit;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

public interface SplitRepository {
    Optional<TransactionSplit> findById(Long id);
    List<TransactionSplit> findSplitsByTxnId(Long txnId);
    List<TransactionSplit> findPendingSplits(int limit);
    List<TransactionSplit> findAll(int limit);
    void deleteSplitsByTxnId(Long txnId);
    TransactionSplit saveSplit(TransactionSplit txnSplit);
    void markAsPosted(Long splitId);

    default List<TransactionSplit> saveSplits(List<TransactionSplit> splits) {
        if (splits == null || splits.isEmpty()) {
            return Collections.emptyList();
        }
        return splits.stream().map(this::saveSplit).toList();
    }
}
