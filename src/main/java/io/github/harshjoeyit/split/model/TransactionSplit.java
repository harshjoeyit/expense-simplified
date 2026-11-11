package io.github.harshjoeyit.split.model;

import io.github.harshjoeyit.core.model.StatementReviewStatus;
import lombok.Builder;

import java.time.LocalDateTime;

@Builder
public record TransactionSplit(
        Long id,
        Long transactionId,
        Integer friendId,
        String friendName,
        double amount,
        SplitStrategy strategy,
        SplitStatus status,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
    public static class TransactionSplitBuilder {
        private Long id;
        private SplitStatus status = SplitStatus.PENDING;
        private LocalDateTime createdAt = LocalDateTime.now();
        private LocalDateTime updatedAt = LocalDateTime.now();
    }

    public TransactionSplit withMarkPosted() {
        return TransactionSplit.builder()
                .id(this.id)
                .transactionId(this.transactionId)
                .friendId(this.friendId)
                .friendName(this.friendName)
                .amount(this.amount)
                .strategy(this.strategy)
                .status(SplitStatus.POSTED)
                .createdAt(this.createdAt)
                .updatedAt(LocalDateTime.now())
                .build();
    }
}