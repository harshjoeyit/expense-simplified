package io.github.harshjoeyit.core.repository;

import io.github.harshjoeyit.core.model.FileType;
import io.github.harshjoeyit.core.model.Statement;
import io.github.harshjoeyit.core.model.StatementReviewStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class InMemoryStatementRepositoryTest {

    private InMemoryStatementRepository repository;

    @BeforeEach
    void setUp() {
        repository = new InMemoryStatementRepository();
    }

    @Test
    void saveAndFindById_returnsSavedStatement() {
        Long statementId = 1L;
        Statement statement = Statement.builder()
                .id(statementId)
                .fileType(FileType.DELIMITED)
                .filePath("/path/to/statement.csv")
                .instrumentId("HDFC_ACC")
                .createdAt(LocalDateTime.now())
                .reviewStatus(StatementReviewStatus.PENDING_REVIEW)
                .build();

        repository.saveStatement(statement);

        Optional<Statement> found = repository.findById(statementId);
        assertThat(found).isPresent().contains(statement);
    }

    @Test
    void findAll_returnsStatementsSortedNewestFirst() {
        LocalDateTime now = LocalDateTime.now();

        Statement older = Statement.builder()
                .id(1L)
                .instrumentId("OLDER")
                .createdAt(now.minusHours(2))
                .build();

        Statement newer = Statement.builder()
                .id(2L)
                .instrumentId("NEWER")
                .createdAt(now)
                .build();

        Statement oldest = Statement.builder()
                .id(3L)
                .instrumentId("OLDEST")
                .createdAt(now.minusDays(1))
                .build();

        repository.saveStatement(older);
        repository.saveStatement(newer);
        repository.saveStatement(oldest);

        List<Statement> all = repository.findAll();

        assertThat(all).containsExactly(newer, older, oldest);
    }

    @Test
    void findLatest_returnsMostRecentStatement() {
        LocalDateTime now = LocalDateTime.now();

        Statement older = Statement.builder()
                .id(1L)
                .createdAt(now.minusHours(1))
                .build();

        Statement newer = Statement.builder()
                .id(2L)
                .createdAt(now)
                .build();

        repository.saveStatement(older);
        repository.saveStatement(newer);

        Optional<Statement> latest = repository.findLatest();
        assertThat(latest).isPresent().contains(newer);
    }

    @Test
    void saveAndFindById_persistsEnrichmentStatusAndError() {
        Long statementId = 1L;
        Statement statement = Statement.builder()
                .id(statementId)
                .fileType(FileType.DELIMITED)
                .filePath("/path/to/statement.csv")
                .instrumentId("HDFC_ACC")
                .createdAt(LocalDateTime.now())
                .reviewStatus(StatementReviewStatus.PENDING_REVIEW)
                .enrichmentStatus(io.github.harshjoeyit.enrichment.model.EnrichmentStatus.FAILED)
                .enrichmentError("Read timed out")
                .build();

        repository.saveStatement(statement);

        Optional<Statement> found = repository.findById(statementId);
        assertThat(found).isPresent().contains(statement);
        assertThat(found.get().enrichmentStatus()).isEqualTo(io.github.harshjoeyit.enrichment.model.EnrichmentStatus.FAILED);
        assertThat(found.get().enrichmentError()).isEqualTo("Read timed out");
    }

    @Test
    void updateEnrichmentStatus_updatesOnlyEnrichmentFieldsWithoutOverwritingReviewStatus() {
        Long statementId = 10L;
        Statement statement = Statement.builder()
                .id(statementId)
                .instrumentId("HDFC_ACC")
                .reviewStatus(StatementReviewStatus.COMPLETED)
                .enrichmentStatus(io.github.harshjoeyit.enrichment.model.EnrichmentStatus.IN_PROGRESS)
                .build();
        repository.saveStatement(statement);

        repository.updateEnrichmentStatus(
                statementId,
                io.github.harshjoeyit.enrichment.model.EnrichmentStatus.FAILED,
                "Email connection timed out"
        );

        Optional<Statement> found = repository.findById(statementId);
        assertThat(found).isPresent();
        assertThat(found.get().reviewStatus()).isEqualTo(StatementReviewStatus.COMPLETED);
        assertThat(found.get().enrichmentStatus()).isEqualTo(io.github.harshjoeyit.enrichment.model.EnrichmentStatus.FAILED);
        assertThat(found.get().enrichmentError()).isEqualTo("Email connection timed out");
    }

    @Test
    void updateReviewStatus_updatesOnlyReviewStatusWithoutOverwritingEnrichmentFields() {
        Long statementId = 11L;
        Statement statement = Statement.builder()
                .id(statementId)
                .instrumentId("HDFC_ACC")
                .reviewStatus(StatementReviewStatus.PENDING_REVIEW)
                .enrichmentStatus(io.github.harshjoeyit.enrichment.model.EnrichmentStatus.COMPLETED)
                .build();
        repository.saveStatement(statement);

        repository.updateReviewStatus(statementId, StatementReviewStatus.COMPLETED);

        Optional<Statement> found = repository.findById(statementId);
        assertThat(found).isPresent();
        assertThat(found.get().reviewStatus()).isEqualTo(StatementReviewStatus.COMPLETED);
        assertThat(found.get().enrichmentStatus()).isEqualTo(io.github.harshjoeyit.enrichment.model.EnrichmentStatus.COMPLETED);
    }

    @Test
    void countByInstrumentId_returnsMatchingStatementCount() {
        repository.saveStatement(Statement.builder().id(1L).instrumentId("hdfc-acc").build());
        repository.saveStatement(Statement.builder().id(2L).instrumentId("hdfc-acc").build());
        repository.saveStatement(Statement.builder().id(3L).instrumentId("scapia-cc").build());

        assertThat(repository.countByInstrumentId("hdfc-acc")).isEqualTo(2);
        assertThat(repository.countByInstrumentId("scapia-cc")).isEqualTo(1);
        assertThat(repository.countByInstrumentId("missing")).isEqualTo(0);
    }
}
