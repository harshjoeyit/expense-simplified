package io.github.harshjoeyit.core.repository;

import io.github.harshjoeyit.core.model.Statement;
import io.github.harshjoeyit.core.model.StatementReviewStatus;
import io.github.harshjoeyit.enrichment.model.EnrichmentStatus;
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
public class InMemoryStatementRepository implements StatementRepository {

    private final Map<Long, Statement> statements = new ConcurrentHashMap<>();
    private final AtomicLong idSequence = new AtomicLong(0);

    @Override
    public Optional<Statement> findById(Long statementId) {
        if (statementId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(statements.get(statementId));
    }

    @Override
    public Optional<Statement> findLatest() {
        return statements.values()
                .stream()
                .max(Comparator.comparing(Statement::createdAt));
    }

    @Override
    public List<Statement> findAll() {
        return statements.values()
                .stream()
                .sorted(Comparator.comparing(Statement::createdAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
    }

    @Override
    public Statement saveStatement(Statement statement) {
        if (statement == null) {
            return null;
        }
        Statement toSave = statement;
        if (statement.id() == null) {
            toSave = Statement.builder()
                    .id(idSequence.incrementAndGet())
                    .fileType(statement.fileType())
                    .filePath(statement.filePath())
                    .instrumentId(statement.instrumentId())
                    .reviewStatus(statement.reviewStatus())
                    .enrichmentStatus(statement.enrichmentStatus())
                    .enrichmentError(statement.enrichmentError())
                    .createdAt(statement.createdAt())
                    .updatedAt(statement.updatedAt())
                    .build();
        }
        this.statements.put(toSave.id(), toSave);
        log.info("statement upserted: {}", toSave);
        return toSave;
    }

    @Override
    public void updateEnrichmentStatus(Long statementId, EnrichmentStatus status, String error) {
        if (statementId == null || status == null) {
            return;
        }
        statements.computeIfPresent(statementId, (id, existing) -> existing.toBuilder()
                .enrichmentStatus(status)
                .enrichmentError(error)
                .updatedAt(LocalDateTime.now())
                .build());
    }

    @Override
    public void updateReviewStatus(Long statementId, StatementReviewStatus reviewStatus) {
        if (statementId == null || reviewStatus == null) {
            return;
        }
        statements.computeIfPresent(statementId, (id, existing) -> existing.toBuilder()
                .reviewStatus(reviewStatus)
                .updatedAt(LocalDateTime.now())
                .build());
    }

    @Override
    public long countByInstrumentId(String instrumentId) {
        if (instrumentId == null || instrumentId.isBlank()) {
            return 0;
        }
        return statements.values().stream()
                .filter(s -> instrumentId.equals(s.instrumentId()))
                .count();
    }
}
