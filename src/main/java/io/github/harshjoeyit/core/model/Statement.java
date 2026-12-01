package io.github.harshjoeyit.core.model;

import io.github.harshjoeyit.enrichment.model.EnrichmentStatus;
import lombok.Builder;

import java.time.LocalDateTime;

/**
 * Statement represents a csv,pdf statement
 */
@Builder(toBuilder = true)
public record Statement (
    Long id,
    FileType fileType,
    String filePath,
    String instrumentId,                // FK to Instrument
    StatementReviewStatus reviewStatus,  // e.g. PENDING_REVIEW, COMPLETED
    EnrichmentStatus enrichmentStatus,
    String enrichmentError,
    LocalDateTime createdAt,
    LocalDateTime updatedAt
){
    public static class StatementBuilder {
        private Long id;
        private StatementReviewStatus reviewStatus = StatementReviewStatus.PENDING_REVIEW;
        private EnrichmentStatus enrichmentStatus = EnrichmentStatus.NOT_STARTED;
        private LocalDateTime createdAt = LocalDateTime.now();
        private LocalDateTime updatedAt = LocalDateTime.now();
    }

    public Statement(Long id, FileType fileType, String filePath, String instrumentId,
                     StatementReviewStatus reviewStatus, LocalDateTime createdAt, LocalDateTime updatedAt) {
        this(id, fileType, filePath, instrumentId, reviewStatus, EnrichmentStatus.NOT_STARTED, null, createdAt, updatedAt);
    }

    public Statement withMarkComplete() {
        return Statement.builder()
                .id(this.id)
                .filePath(this.filePath)
                .fileType(this.fileType)
                .instrumentId(this.instrumentId)
                .createdAt(this.createdAt)
                .updatedAt(LocalDateTime.now())
                .reviewStatus(StatementReviewStatus.COMPLETED)
                .enrichmentStatus(this.enrichmentStatus)
                .enrichmentError(this.enrichmentError)
                .build();
    }
}
