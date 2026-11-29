package io.github.harshjoeyit.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "spring.shell.interactive.enabled=false",
        "spring.datasource.url=jdbc:sqlite:target/test-expense-simplified.db?journal_mode=WAL&foreign_keys=ON"
})
@org.springframework.test.context.TestExecutionListeners(listeners = {
        org.springframework.test.context.support.DependencyInjectionTestExecutionListener.class
})
class DatabaseMigrationTest {

    @Autowired
    private DataSource dataSource;

    @Test
    void databaseAndTablesAreCreated() throws Exception {
        try (Connection conn = dataSource.getConnection()) {
            List<String> tables = new ArrayList<>();
            try (ResultSet rs = conn.getMetaData().getTables(null, null, "%", new String[]{"TABLE"})) {
                while (rs.next()) {
                    tables.add(rs.getString("TABLE_NAME"));
                }
            }
            System.out.println("Created tables in SQLite: " + tables);
            assertThat(tables).contains("statements", "transactions", "transaction_splits", "mapping_rules", "friends", "transaction_items", "app_settings");
        }
    }

    @Test
    void transactionSplitsUniqueConstraintRejectsDuplicates() throws Exception {
        try (Connection conn = dataSource.getConnection();
             java.sql.Statement stmt = conn.createStatement()) {
            stmt.execute("INSERT OR IGNORE INTO statements (id, file_type, file_path, instrument_id, review_status, created_at, updated_at) " +
                    "VALUES (9999, 'DELIMITED', '/dummy', 'INST', 'PENDING_REVIEW', '2026-11-27T10:00:00', '2026-11-27T10:00:00')");
            stmt.execute("INSERT OR IGNORE INTO transactions (id, statement_id, instrument_id, amount, direction, type, datetime, review_status, raw_txn, created_at, updated_at) " +
                    "VALUES (9999, 9999, 'INST', 100.0, 'DEBIT', 'PURCHASE', '2026-11-27T10:00:00', 'PENDING', 'raw', '2026-11-27T10:00:00', '2026-11-27T10:00:00')");

            stmt.execute("DELETE FROM transaction_splits WHERE transaction_id = 9999");
            stmt.execute("INSERT INTO transaction_splits (transaction_id, friend_id, friend_name, amount, strategy, status, created_at, updated_at) " +
                    "VALUES (9999, 1, 'Ankit', 50.0, 'EQUAL', 'PENDING', '2026-11-27T10:00:00', '2026-11-27T10:00:00')");

            org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                    stmt.execute("INSERT INTO transaction_splits (transaction_id, friend_id, friend_name, amount, strategy, status, created_at, updated_at) " +
                            "VALUES (9999, 1, 'Ankit', 50.0, 'EQUAL', 'PENDING', '2026-11-27T10:00:00', '2026-11-27T10:00:00')")
            ).isInstanceOf(java.sql.SQLException.class)
             .hasMessageContaining("UNIQUE constraint failed");
        }
    }

    @Test
    void appSettingsTableHasExpectedColumns() throws Exception {
        try (Connection conn = dataSource.getConnection();
             ResultSet rs = conn.getMetaData().getColumns(null, null, "app_settings", "%")) {
            List<String> columns = new ArrayList<>();
            while (rs.next()) {
                columns.add(rs.getString("COLUMN_NAME"));
            }
            assertThat(columns).contains("setting_key", "setting_value", "description", "created_at", "updated_at");
        }
    }
}
