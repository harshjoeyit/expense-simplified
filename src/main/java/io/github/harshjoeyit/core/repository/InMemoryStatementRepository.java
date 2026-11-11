package io.github.harshjoeyit.core.repository;

import io.github.harshjoeyit.core.model.Statement;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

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
                    .createdAt(statement.createdAt())
                    .updatedAt(statement.updatedAt())
                    .build();
        }
        this.statements.put(toSave.id(), toSave);
        log.info("statement upserted: {}", toSave);
        return toSave;
    }
}
