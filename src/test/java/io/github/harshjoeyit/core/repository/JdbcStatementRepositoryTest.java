package io.github.harshjoeyit.core.repository;

import io.github.harshjoeyit.core.model.FileType;
import io.github.harshjoeyit.core.model.Statement;
import io.github.harshjoeyit.core.model.StatementReviewStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.support.DependencyInjectionTestExecutionListener;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "app.persistence=sqlite",
        "spring.shell.interactive.enabled=false",
        "spring.datasource.url=jdbc:sqlite:target/test-expense-simplified.db?journal_mode=WAL&foreign_keys=ON"
})
@TestExecutionListeners(listeners = {
        DependencyInjectionTestExecutionListener.class
})
class JdbcStatementRepositoryTest {

    @Autowired
    private JdbcStatementRepository repository;

    @Autowired
    private JdbcClient jdbcClient;

    @BeforeEach
    void setUp() {
        jdbcClient.sql("DELETE FROM statements").update();
    }

    @Test
    void saveAndFindById_returnsSavedStatement() {
        Long statementId = 1L;
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);

        Statement statement = Statement.builder()
                .id(statementId)
                .fileType(FileType.DELIMITED)
                .filePath("/path/to/statement.csv")
                .instrumentId("HDFC_ACC")
                .createdAt(now)
                .updatedAt(now)
                .reviewStatus(StatementReviewStatus.PENDING_REVIEW)
                .build();

        repository.saveStatement(statement);

        Optional<Statement> found = repository.findById(statementId);
        assertThat(found).isPresent();
        assertThat(found.get().id()).isEqualTo(statementId);
        assertThat(found.get().fileType()).isEqualTo(FileType.DELIMITED);
        assertThat(found.get().filePath()).isEqualTo("/path/to/statement.csv");
        assertThat(found.get().instrumentId()).isEqualTo("HDFC_ACC");
        assertThat(found.get().reviewStatus()).isEqualTo(StatementReviewStatus.PENDING_REVIEW);
    }

    @Test
    void saveStatement_updatesExistingStatementOnConflict() {
        Long statementId = 1L;
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);

        Statement statement = Statement.builder()
                .id(statementId)
                .fileType(FileType.DELIMITED)
                .filePath("/path/to/statement.csv")
                .instrumentId("HDFC_ACC")
                .createdAt(now)
                .updatedAt(now)
                .reviewStatus(StatementReviewStatus.PENDING_REVIEW)
                .build();

        repository.saveStatement(statement);

        Statement completed = statement.withMarkComplete();
        repository.saveStatement(completed);

        Optional<Statement> found = repository.findById(statementId);
        assertThat(found).isPresent();
        assertThat(found.get().reviewStatus()).isEqualTo(StatementReviewStatus.COMPLETED);
    }

    @Test
    void findAll_returnsStatementsSortedNewestFirst() {
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);

        Statement older = Statement.builder()
                .id(1L)
                .fileType(FileType.DELIMITED)
                .filePath("/path/older.csv")
                .instrumentId("OLDER")
                .createdAt(now.minusHours(2))
                .updatedAt(now.minusHours(2))
                .build();

        Statement newer = Statement.builder()
                .id(2L)
                .fileType(FileType.DELIMITED)
                .filePath("/path/newer.csv")
                .instrumentId("NEWER")
                .createdAt(now)
                .updatedAt(now)
                .build();

        Statement oldest = Statement.builder()
                .id(3L)
                .fileType(FileType.DELIMITED)
                .filePath("/path/oldest.csv")
                .instrumentId("OLDEST")
                .createdAt(now.minusDays(1))
                .updatedAt(now.minusDays(1))
                .build();

        repository.saveStatement(older);
        repository.saveStatement(newer);
        repository.saveStatement(oldest);

        List<Statement> all = repository.findAll();

        assertThat(all).hasSize(3);
        assertThat(all.get(0).id()).isEqualTo(newer.id());
        assertThat(all.get(1).id()).isEqualTo(older.id());
        assertThat(all.get(2).id()).isEqualTo(oldest.id());
    }

    @Test
    void findLatest_returnsMostRecentStatement() {
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);

        Statement older = Statement.builder()
                .id(1L)
                .fileType(FileType.DELIMITED)
                .filePath("/path/older.csv")
                .instrumentId("OLDER")
                .createdAt(now.minusHours(1))
                .updatedAt(now.minusHours(1))
                .build();

        Statement newer = Statement.builder()
                .id(2L)
                .fileType(FileType.DELIMITED)
                .filePath("/path/newer.csv")
                .instrumentId("NEWER")
                .createdAt(now)
                .updatedAt(now)
                .build();

        repository.saveStatement(older);
        repository.saveStatement(newer);

        Optional<Statement> latest = repository.findLatest();
        assertThat(latest).isPresent();
        assertThat(latest.get().id()).isEqualTo(newer.id());
    }

    @Test
    void saveAndFindById_persistsAndRetrievesEnrichmentStatusAndError() {
        Long statementId = 100L;
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);

        Statement statement = Statement.builder()
                .id(statementId)
                .fileType(FileType.DELIMITED)
                .filePath("/path/to/statement.csv")
                .instrumentId("HDFC_ACC")
                .createdAt(now)
                .updatedAt(now)
                .reviewStatus(StatementReviewStatus.PENDING_REVIEW)
                .enrichmentStatus(io.github.harshjoeyit.enrichment.model.EnrichmentStatus.FAILED)
                .enrichmentError("Connection timed out")
                .build();

        repository.saveStatement(statement);

        Optional<Statement> found = repository.findById(statementId);
        assertThat(found).isPresent();
        assertThat(found.get().enrichmentStatus()).isEqualTo(io.github.harshjoeyit.enrichment.model.EnrichmentStatus.FAILED);
        assertThat(found.get().enrichmentError()).isEqualTo("Connection timed out");
    }

    @Test
    void saveStatement_updatesEnrichmentStatusOnConflict() {
        Long statementId = 101L;
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);

        Statement statement = Statement.builder()
                .id(statementId)
                .fileType(FileType.DELIMITED)
                .filePath("/path/to/statement.csv")
                .instrumentId("HDFC_ACC")
                .createdAt(now)
                .updatedAt(now)
                .reviewStatus(StatementReviewStatus.PENDING_REVIEW)
                .enrichmentStatus(io.github.harshjoeyit.enrichment.model.EnrichmentStatus.IN_PROGRESS)
                .build();

        repository.saveStatement(statement);

        Statement updated = statement.toBuilder()
                .enrichmentStatus(io.github.harshjoeyit.enrichment.model.EnrichmentStatus.COMPLETED)
                .enrichmentError(null)
                .build();
        repository.saveStatement(updated);

        Optional<Statement> found = repository.findById(statementId);
        assertThat(found).isPresent();
        assertThat(found.get().enrichmentStatus()).isEqualTo(io.github.harshjoeyit.enrichment.model.EnrichmentStatus.COMPLETED);
        assertThat(found.get().enrichmentError()).isNull();
    }

    @Test
    void updateEnrichmentStatus_updatesOnlyEnrichmentFieldsWithoutOverwritingReviewStatus() {
        Long statementId = 102L;
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);

        Statement statement = Statement.builder()
                .id(statementId)
                .fileType(FileType.DELIMITED)
                .filePath("/path/to/statement.csv")
                .instrumentId("HDFC_ACC")
                .createdAt(now)
                .updatedAt(now)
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
        Long statementId = 103L;
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);

        Statement statement = Statement.builder()
                .id(statementId)
                .fileType(FileType.DELIMITED)
                .filePath("/path/to/statement.csv")
                .instrumentId("HDFC_ACC")
                .createdAt(now)
                .updatedAt(now)
                .reviewStatus(StatementReviewStatus.PENDING_REVIEW)
                .enrichmentStatus(io.github.harshjoeyit.enrichment.model.EnrichmentStatus.COMPLETED)
                .enrichmentError(null)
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
        repository.saveStatement(Statement.builder()
                .id(1L).fileType(FileType.DELIMITED).filePath("/tmp/s1.csv").instrumentId("hdfc-acc").build());
        repository.saveStatement(Statement.builder()
                .id(2L).fileType(FileType.DELIMITED).filePath("/tmp/s2.csv").instrumentId("hdfc-acc").build());
        repository.saveStatement(Statement.builder()
                .id(3L).fileType(FileType.DELIMITED).filePath("/tmp/s3.csv").instrumentId("scapia-cc").build());

        assertThat(repository.countByInstrumentId("hdfc-acc")).isEqualTo(2);
        assertThat(repository.countByInstrumentId("scapia-cc")).isEqualTo(1);
        assertThat(repository.countByInstrumentId("missing")).isEqualTo(0);
    }
}
