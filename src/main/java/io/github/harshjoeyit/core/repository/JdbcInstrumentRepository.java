package io.github.harshjoeyit.core.repository;

import io.github.harshjoeyit.core.model.StatementType;
import io.github.harshjoeyit.core.model.Instrument;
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
public class JdbcInstrumentRepository implements InstrumentRepository {

    private final JdbcClient jdbcClient;

    private static final RowMapper<Instrument> ROW_MAPPER = (rs, rowNum) -> {
        String statementTypeStr = rs.getString("statement_type");
        StatementType statementType = statementTypeStr != null ? StatementType.valueOf(statementTypeStr) : null;

        return Instrument.builder()
                .id(rs.getString("id"))
                .description(rs.getString("description"))
                .lastFourDigits(rs.getString("last_four_digits"))
                .statementType(statementType)
                .userId(rs.getString("user_id"))
                .build();
    };

    public JdbcInstrumentRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public Optional<Instrument> findById(String id) {
        if (id == null) {
            return Optional.empty();
        }
        return jdbcClient.sql("SELECT * FROM instruments WHERE id = :id")
                .param("id", id)
                .query(ROW_MAPPER)
                .optional();
    }

    @Override
    public List<Instrument> findByUserId(String userId) {
        if (userId != null) {
            return jdbcClient.sql("SELECT * FROM instruments WHERE user_id = :userId")
                    .param("userId", userId)
                    .query(ROW_MAPPER)
                    .list();
        }
        return jdbcClient.sql("SELECT * FROM instruments")
                .query(ROW_MAPPER)
                .list();
    }

    @Override
    public List<Instrument> findAll() {
        return jdbcClient.sql("SELECT * FROM instruments ORDER BY id ASC")
                .query(ROW_MAPPER)
                .list();
    }

    @Override
    public void saveInstrument(Instrument instrument) {
        if (instrument == null || instrument.id() == null) {
            log.warn("Cannot save null instrument or instrument without ID");
            return;
        }

        String sql = """
                INSERT INTO instruments (id, description, last_four_digits, statement_type, user_id, created_at, updated_at)
                VALUES (:id, :description, :lastFourDigits, :statementType, :userId, :createdAt, :updatedAt)
                ON CONFLICT(id) DO UPDATE SET
                    description      = excluded.description,
                    last_four_digits = excluded.last_four_digits,
                    statement_type   = excluded.statement_type,
                    user_id          = excluded.user_id,
                    updated_at       = excluded.updated_at
                """;

        String now = LocalDateTime.now().toString();

        jdbcClient.sql(sql)
                .param("id", instrument.id())
                .param("description", instrument.description())
                .param("lastFourDigits", instrument.lastFourDigits())
                .param("statementType", instrument.statementType() != null ? instrument.statementType().name() : null)
                .param("userId", instrument.userId())
                .param("createdAt", now)
                .param("updatedAt", now)
                .update();

        log.debug("Instrument upserted in SQLite: {}", instrument.id());
    }

    @Override
    public void deleteById(String id) {
        if (id == null || id.isBlank()) {
            return;
        }
        jdbcClient.sql("DELETE FROM instruments WHERE id = :id")
                .param("id", id)
                .update();
        log.debug("Instrument deleted from SQLite: {}", id);
    }
}
