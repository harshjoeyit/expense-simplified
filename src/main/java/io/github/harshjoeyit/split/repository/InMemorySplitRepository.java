package io.github.harshjoeyit.split.repository;

import io.github.harshjoeyit.split.model.SplitStatus;
import io.github.harshjoeyit.split.model.TransactionSplit;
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
public class InMemorySplitRepository implements SplitRepository {

    private final Map<Long, TransactionSplit> splits = new ConcurrentHashMap<>();
    private final AtomicLong idSequence = new AtomicLong(0);

    @Override
    public Optional<TransactionSplit> findById(Long id) {
        return Optional.ofNullable(splits.get(id));
    }

    @Override
    public List<TransactionSplit> findSplitsByTxnId(Long txnId) {
        return splits.values()
                .stream()
                .filter(split -> Objects.equals(split.transactionId(), txnId))
                .toList();
    }

    @Override
    public List<TransactionSplit> findPendingSplits(int limit) {
        if (limit <= 0) {
            log.warn("Invalid limit: {}. Expected a positive integer.", limit);
            return List.of();
        }

        return splits.values()
                .stream()
                .filter(split -> split.status().equals(SplitStatus.PENDING))
                .sorted(Comparator.comparing(TransactionSplit::createdAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(limit)
                .toList();
    }

    @Override
    public List<TransactionSplit> findAll(int limit) {
        if (limit <= 0) {
            log.warn("Invalid limit: {}. Expected a positive integer.", limit);
            return List.of();
        }

        return splits.values()
                .stream()
                .sorted(Comparator.comparing(TransactionSplit::createdAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(limit)
                .toList();
    }

    @Override
    public void deleteSplitsByTxnId(Long txnId) {
        if (txnId == null) {
            log.warn("Failed to delete splits. Expected txnId to be non-null");
            return;
        }
        splits.entrySet().removeIf(entry -> txnId.equals(entry.getValue().transactionId()));
    }

    @Override
    public TransactionSplit saveSplit(TransactionSplit split) {
        if (split == null) {
            log.warn("Failed to save null split");
            return null;
        }

        TransactionSplit toSave = split;
        if (split.id() == null) {
            toSave = TransactionSplit.builder()
                    .id(idSequence.incrementAndGet())
                    .transactionId(split.transactionId())
                    .friendId(split.friendId())
                    .friendName(split.friendName())
                    .amount(split.amount())
                    .strategy(split.strategy())
                    .status(split.status())
                    .createdAt(split.createdAt() != null ? split.createdAt() : LocalDateTime.now())
                    .updatedAt(split.updatedAt() != null ? split.updatedAt() : LocalDateTime.now())
                    .build();
        }

        TransactionSplit existingSplit = splits.get(toSave.id());

        if (existingSplit == null) {
            splits.put(toSave.id(), toSave);
        } else {
            TransactionSplit updatedSplit = TransactionSplit.builder()
                    .id(toSave.id())
                    .transactionId(toSave.transactionId())
                    .friendId(toSave.friendId())
                    .friendName(toSave.friendName())
                    .amount(toSave.amount())
                    .strategy(toSave.strategy())
                    .status(toSave.status())
                    .createdAt(existingSplit.createdAt())
                    .updatedAt(LocalDateTime.now())
                    .build();
            splits.put(toSave.id(), updatedSplit);
            toSave = updatedSplit;
        }
        return toSave;
    }

    @Override
    public void markAsPosted(Long splitId) {
        TransactionSplit existingSplit = splits.get(splitId);
        // if not exists, create
        if (existingSplit == null) {
            log.error("Failed to save. Could not find split: {}", splitId);
            return;
        }

        splits.put(splitId, existingSplit.withMarkPosted());
    }
}
