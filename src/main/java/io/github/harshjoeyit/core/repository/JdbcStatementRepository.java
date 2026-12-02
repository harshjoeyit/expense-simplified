package io.github.harshjoeyit.core.repository;

import io.github.harshjoeyit.core.model.FileType;
import io.github.harshjoeyit.core.model.Statement;
import io.github.harshjoeyit.core.model.StatementReviewStatus;
import io.github.harshjoeyit.enrichment.model.EnrichmentStatus;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Slf4j
@Repository
@ConditionalOnProperty(name = "app.persistence", havingValue = "sqlite", matchIfMissing = true)
public class JdbcStatementRepository implements StatementRepository {

    private final JdbcClient jdbcClient;

    // RowMapper to map SQLite columns to Java models, Enums, and LocalDateTime
    private static final RowMapper<Statement> ROW_MAPPER = (rs, rowNum) -> {
        // Columns in DB: id, file_type, file_path, instrument_id, review_status, enrichment_status, enrichment_error, created_at, updated_at
        FileType fileType = rs.getString("file_type") != null
                ? FileType.valueOf(rs.getString("file_type"))
                : null;
        StatementReviewStatus statementReviewStatus = rs.getString("review_status") != null
                ? StatementReviewStatus.valueOf(rs.getString("review_status"))
                : null;
        EnrichmentStatus enrichmentStatus = rs.getString("enrichment_status") != null
                ? EnrichmentStatus.valueOf(rs.getString("enrichment_status"))
                : EnrichmentStatus.NOT_STARTED;
        String enrichmentError = rs.getString("enrichment_error");

        return Statement.builder()
                .id(rs.getLong("id"))
                .fileType(fileType)
                .filePath(rs.getString("file_path"))
                .instrumentId(rs.getString("instrument_id"))
                .reviewStatus(statementReviewStatus)
                .enrichmentStatus(enrichmentStatus)
                .enrichmentError(enrichmentError)
                .createdAt(LocalDateTime.parse(rs.getString("created_at")))
                .updatedAt(LocalDateTime.parse(rs.getString("updated_at")))
                .build();
    };

    public JdbcStatementRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public Optional<Statement> findById(Long statementId) {
        if (statementId == null) {
            return Optional.empty();
        }
        return jdbcClient.sql("SELECT * FROM statements WHERE id = :id")
                .param("id", statementId)
                .query(ROW_MAPPER)
                .optional();
    }

    @Override
    public Optional<Statement> findLatest() {
        // Todo: index on created_at
        return jdbcClient.sql("SELECT * FROM statements ORDER BY created_at DESC, id DESC LIMIT 1")
                .query(ROW_MAPPER)
                .optional();
    }

    @Override
    public List<Statement> findAll() {
        return jdbcClient.sql("SELECT * FROM statements ORDER BY created_at DESC, id DESC")
                .query(ROW_MAPPER)
                .list();
    }

    @Override
    public Statement saveStatement(Statement statement) {
        if (statement == null) {
            log.warn("Cannot save null statement");
            return null;
        }

        LocalDateTime createdAt = statement.createdAt() != null ? statement.createdAt() : LocalDateTime.now();
        LocalDateTime updatedAt = statement.updatedAt() != null ? statement.updatedAt() : LocalDateTime.now();
        EnrichmentStatus enrichmentStatus = statement.enrichmentStatus() != null ? statement.enrichmentStatus() : EnrichmentStatus.NOT_STARTED;

        if (statement.id() == null) {
            String sql = """
                    INSERT INTO statements (file_type, file_path, instrument_id, review_status, enrichment_status, enrichment_error, created_at, updated_at)
                    VALUES (:fileType, :filePath, :instrumentId, :reviewStatus, :enrichmentStatus, :enrichmentError, :createdAt, :updatedAt)
                    RETURNING id
                    """;

            Long generatedId = jdbcClient.sql(sql)
                    .param("fileType", statement.fileType() != null ? statement.fileType().name() : null)
                    .param("filePath", statement.filePath())
                    .param("instrumentId", statement.instrumentId())
                    .param("reviewStatus", statement.reviewStatus() != null ? statement.reviewStatus().name() : null)
                    .param("enrichmentStatus", enrichmentStatus.name())
                    .param("enrichmentError", statement.enrichmentError())
                    .param("createdAt", createdAt.toString())
                    .param("updatedAt", updatedAt.toString())
                    .query(Long.class)
                    .single();

            log.info("Statement inserted in SQLite: {}", generatedId);

            return Statement.builder()
                    .id(generatedId)
                    .fileType(statement.fileType())
                    .filePath(statement.filePath())
                    .instrumentId(statement.instrumentId())
                    .reviewStatus(statement.reviewStatus())
                    .enrichmentStatus(enrichmentStatus)
                    .enrichmentError(statement.enrichmentError())
                    .createdAt(createdAt)
                    .updatedAt(updatedAt)
                    .build();
        } else {
            String sql = """
                    INSERT INTO statements (id, file_type, file_path, instrument_id, review_status, enrichment_status, enrichment_error, created_at, updated_at)
                    VALUES (:id, :fileType, :filePath, :instrumentId, :reviewStatus, :enrichmentStatus, :enrichmentError, :createdAt, :updatedAt)
                    ON CONFLICT(id) DO UPDATE SET
                        review_status     = excluded.review_status,
                        enrichment_status = excluded.enrichment_status,
                        enrichment_error  = excluded.enrichment_error,
                        updated_at        = excluded.updated_at
                    """;

            jdbcClient.sql(sql)
                    .param("id", statement.id())
                    .param("fileType", statement.fileType() != null ? statement.fileType().name() : null)
                    .param("filePath", statement.filePath())
                    .param("instrumentId", statement.instrumentId())
                    .param("reviewStatus", statement.reviewStatus() != null ? statement.reviewStatus().name() : null)
                    .param("enrichmentStatus", enrichmentStatus.name())
                    .param("enrichmentError", statement.enrichmentError())
                    .param("createdAt", createdAt.toString())
                    .param("updatedAt", updatedAt.toString())
                    .update();

            log.info("Statement upserted in SQLite: {}", statement.id());
            return statement;
        }
    }

    @Override
    public void updateEnrichmentStatus(Long statementId, EnrichmentStatus status, String error) {
        if (statementId == null || status == null) {
            return;
        }
        String sql = """
                UPDATE statements
                SET enrichment_status = :enrichmentStatus,
                    enrichment_error  = :enrichmentError,
                    updated_at        = :updatedAt
                WHERE id = :id
                """;
        jdbcClient.sql(sql)
                .param("id", statementId)
                .param("enrichmentStatus", status.name())
                .param("enrichmentError", error)
                .param("updatedAt", LocalDateTime.now().toString())
                .update();
    }

    @Override
    public void updateReviewStatus(Long statementId, StatementReviewStatus reviewStatus) {
        if (statementId == null || reviewStatus == null) {
            return;
        }
        String sql = """
                UPDATE statements
                SET review_status = :reviewStatus,
                    updated_at    = :updatedAt
                WHERE id = :id
                """;
        jdbcClient.sql(sql)
                .param("id", statementId)
                .param("reviewStatus", reviewStatus.name())
                .param("updatedAt", LocalDateTime.now().toString())
                .update();
    }

    @Override
    public long countByInstrumentId(String instrumentId) {
        if (instrumentId == null || instrumentId.isBlank()) {
            return 0;
        }
        return jdbcClient.sql("SELECT COUNT(*) FROM statements WHERE instrument_id = :instrumentId")
                .param("instrumentId", instrumentId)
                .query(Long.class)
                .optional()
                .orElse(0L);
    }
}
