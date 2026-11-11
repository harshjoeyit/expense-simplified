package io.github.harshjoeyit.core.repository;

import io.github.harshjoeyit.core.model.Statement;

import java.util.List;
import java.util.Optional;

public interface StatementRepository {
    Optional<Statement> findById(Long statementId);
    Optional<Statement> findLatest();
    List<Statement> findAll();
    Statement saveStatement(Statement statement);
}
