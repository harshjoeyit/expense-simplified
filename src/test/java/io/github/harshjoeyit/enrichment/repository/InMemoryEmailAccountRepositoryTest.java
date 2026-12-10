package io.github.harshjoeyit.enrichment.repository;

import io.github.harshjoeyit.enrichment.model.EmailAccount;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class InMemoryEmailAccountRepositoryTest {

    private InMemoryEmailAccountRepository repository;

    @BeforeEach
    void setUp() {
        repository = new InMemoryEmailAccountRepository();
    }

    @Test
    void saveAndFindAll_returnsSortedAccounts() {
        repository.save(sample("Work Gmail", true));
        repository.save(sample("Personal Gmail", false));

        List<EmailAccount> all = repository.findAll();
        assertThat(all).extracting(EmailAccount::name).containsExactly("Personal Gmail", "Work Gmail");

        List<EmailAccount> enabled = repository.findEnabled();
        assertThat(enabled).extracting(EmailAccount::name).containsExactly("Work Gmail");
    }

    @Test
    void findByName_isCaseInsensitive() {
        repository.save(sample("Personal Gmail", true));

        assertThat(repository.findByName("personal gmail")).isPresent();
        assertThat(repository.findByName("missing")).isEmpty();
    }

    @Test
    void updateAndDeleteById_modifiesAndRemovesAccount() {
        EmailAccount saved = repository.save(sample("Personal Gmail", true));
        EmailAccount updated = repository.update(new EmailAccount(
                saved.id(), "Personal Gmail", "imap.gmail.com", 993, true,
                "user@gmail.com", "new-pass", List.of("SWIGGY"), 20,
                List.of("INBOX"), false, saved.createdAt(), saved.updatedAt()
        ));

        assertThat(updated.password()).isEqualTo("new-pass");
        assertThat(updated.enabled()).isFalse();
        assertThat(repository.findEnabled()).isEmpty();

        repository.deleteById(saved.id());
        assertThat(repository.findById(saved.id())).isEmpty();
    }

    private static EmailAccount sample(String name, boolean enabled) {
        return new EmailAccount(
                null, name, "imap.gmail.com", 993, true,
                "user@gmail.com", "secret",
                EmailAccount.DEFAULT_PLATFORMS, 15, EmailAccount.DEFAULT_FOLDERS,
                enabled, null, null
        );
    }
}
