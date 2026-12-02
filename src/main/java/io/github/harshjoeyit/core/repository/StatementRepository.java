package io.github.harshjoeyit.core.repository;

import io.github.harshjoeyit.core.model.Statement;
import io.github.harshjoeyit.core.model.StatementReviewStatus;
import io.github.harshjoeyit.enrichment.model.EnrichmentStatus;

import java.util.List;
import java.util.Optional;

public interface StatementRepository {
    Optional<Statement> findById(Long statementId);
    Optional<Statement> findLatest();
    List<Statement> findAll();
    Statement saveStatement(Statement statement);
    void updateEnrichmentStatus(Long statementId, EnrichmentStatus status, String error);
    void updateReviewStatus(Long statementId, StatementReviewStatus reviewStatus);
    long countByInstrumentId(String instrumentId);
}
