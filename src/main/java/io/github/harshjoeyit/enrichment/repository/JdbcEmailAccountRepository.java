package io.github.harshjoeyit.enrichment.repository;

import io.github.harshjoeyit.enrichment.model.EmailAccount;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

@Repository
@ConditionalOnProperty(name = "app.persistence", havingValue = "sqlite", matchIfMissing = true)
public class JdbcEmailAccountRepository implements EmailAccountRepository {

    private final JdbcClient jdbcClient;

    public JdbcEmailAccountRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public List<EmailAccount> findAll() {
        String sql = "SELECT * FROM email_accounts ORDER BY LOWER(name) ASC";
        return jdbcClient.sql(sql)
                .query(this::mapRow)
                .list();
    }

    @Override
    public List<EmailAccount> findEnabled() {
        String sql = "SELECT * FROM email_accounts WHERE enabled = 1 ORDER BY LOWER(name) ASC";
        return jdbcClient.sql(sql)
                .query(this::mapRow)
                .list();
    }

    @Override
    public Optional<EmailAccount> findById(Long id) {
        if (id == null) {
            return Optional.empty();
        }
        String sql = "SELECT * FROM email_accounts WHERE id = :id";
        return jdbcClient.sql(sql)
                .param("id", id)
                .query(this::mapRow)
                .optional();
    }

    @Override
    public Optional<EmailAccount> findByName(String name) {
        if (name == null) {
            return Optional.empty();
        }
        String sql = "SELECT * FROM email_accounts WHERE LOWER(name) = LOWER(:name)";
        return jdbcClient.sql(sql)
                .param("name", name.trim())
                .query(this::mapRow)
                .optional();
    }

    @Override
    public EmailAccount save(EmailAccount account) {
        String now = LocalDateTime.now().toString();
        String sql = """
                INSERT INTO email_accounts (name, host, port, ssl, username, password, platforms, timeout_seconds, folders, enabled, created_at, updated_at)
                VALUES (:name, :host, :port, :ssl, :username, :password, :platforms, :timeoutSeconds, :folders, :enabled, :createdAt, :updatedAt)
                """;
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcClient.sql(sql)
                .param("name", account.name())
                .param("host", account.host())
                .param("port", account.port())
                .param("ssl", account.ssl() ? 1 : 0)
                .param("username", account.username())
                .param("password", account.password())
                .param("platforms", joinList(account.platforms()))
                .param("timeoutSeconds", account.timeoutSeconds())
                .param("folders", joinList(account.folders()))
                .param("enabled", account.enabled() ? 1 : 0)
                .param("createdAt", now)
                .param("updatedAt", now)
                .update(keyHolder);

        Long generatedId = keyHolder.getKey() != null ? keyHolder.getKey().longValue() : null;
        return findById(generatedId).orElseThrow();
    }

    @Override
    public EmailAccount update(EmailAccount account) {
        String now = LocalDateTime.now().toString();
        String sql = """
                UPDATE email_accounts
                SET name = :name,
                    host = :host,
                    port = :port,
                    ssl = :ssl,
                    username = :username,
                    password = :password,
                    platforms = :platforms,
                    timeout_seconds = :timeoutSeconds,
                    folders = :folders,
                    enabled = :enabled,
                    updated_at = :updatedAt
                WHERE id = :id
                """;
        jdbcClient.sql(sql)
                .param("id", account.id())
                .param("name", account.name())
                .param("host", account.host())
                .param("port", account.port())
                .param("ssl", account.ssl() ? 1 : 0)
                .param("username", account.username())
                .param("password", account.password())
                .param("platforms", joinList(account.platforms()))
                .param("timeoutSeconds", account.timeoutSeconds())
                .param("folders", joinList(account.folders()))
                .param("enabled", account.enabled() ? 1 : 0)
                .param("updatedAt", now)
                .update();

        return findById(account.id()).orElseThrow();
    }

    @Override
    public void deleteById(Long id) {
        if (id != null) {
            jdbcClient.sql("DELETE FROM email_accounts WHERE id = :id")
                    .param("id", id)
                    .update();
        }
    }

    private EmailAccount mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new EmailAccount(
                rs.getLong("id"),
                rs.getString("name"),
                rs.getString("host"),
                rs.getInt("port"),
                rs.getInt("ssl") == 1,
                rs.getString("username"),
                rs.getString("password"),
                splitList(rs.getString("platforms")),
                rs.getInt("timeout_seconds"),
                splitList(rs.getString("folders")),
                rs.getInt("enabled") == 1,
                LocalDateTime.parse(rs.getString("created_at")),
                LocalDateTime.parse(rs.getString("updated_at"))
        );
    }

    private static String joinList(List<String> values) {
        if (values == null || values.isEmpty()) {
            return "";
        }
        return String.join(",", values);
    }

    private static List<String> splitList(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }
}
