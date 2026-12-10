package io.github.harshjoeyit.enrichment.repository;

import io.github.harshjoeyit.enrichment.model.EmailAccount;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.support.DependencyInjectionTestExecutionListener;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "app.persistence=sqlite",
        "spring.shell.interactive.enabled=false",
        "spring.datasource.url=jdbc:sqlite:target/test-expense-simplified.db?journal_mode=WAL&foreign_keys=ON"
})
@TestExecutionListeners(listeners = {
        DependencyInjectionTestExecutionListener.class
})
class JdbcEmailAccountRepositoryTest {

    @Autowired
    private JdbcEmailAccountRepository repository;

    @Autowired
    private JdbcClient jdbcClient;

    @BeforeEach
    void setUp() {
        jdbcClient.sql("DELETE FROM email_accounts").update();
    }

    @Test
    void saveFindUpdateAndDelete_persistsEmailAccount() {
        EmailAccount saved = repository.save(new EmailAccount(
                null, "Personal Gmail", "imap.gmail.com", 993, true,
                "me@gmail.com", "app-pass",
                List.of("SWIGGY", "AMAZON"), 15, List.of("INBOX", "[Gmail]/All Mail"),
                true, null, null
        ));

        assertThat(saved.id()).isNotNull();
        assertThat(repository.findByName("personal gmail")).isPresent();
        assertThat(repository.findEnabled()).hasSize(1);

        EmailAccount updated = repository.update(new EmailAccount(
                saved.id(), "Personal Gmail", "imap.gmail.com", 993, true,
                "me@gmail.com", "updated-pass",
                List.of("FLIPKART"), 25, List.of("INBOX"),
                false, saved.createdAt(), saved.updatedAt()
        ));

        assertThat(updated.password()).isEqualTo("updated-pass");
        assertThat(updated.platforms()).containsExactly("FLIPKART");
        assertThat(updated.timeoutSeconds()).isEqualTo(25);
        assertThat(updated.enabled()).isFalse();
        assertThat(repository.findEnabled()).isEmpty();

        repository.deleteById(saved.id());
        assertThat(repository.findAll()).isEmpty();
    }
}
