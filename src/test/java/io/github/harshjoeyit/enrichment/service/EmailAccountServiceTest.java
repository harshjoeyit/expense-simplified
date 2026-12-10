package io.github.harshjoeyit.enrichment.service;

import io.github.harshjoeyit.enrichment.client.ImapEmailReader;
import io.github.harshjoeyit.enrichment.model.ConnectionTestResult;
import io.github.harshjoeyit.enrichment.model.EmailAccount;
import io.github.harshjoeyit.enrichment.model.EmailAccountSaveResult;
import io.github.harshjoeyit.enrichment.repository.InMemoryEmailAccountRepository;
import jakarta.mail.AuthenticationFailedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class EmailAccountServiceTest {

    private InMemoryEmailAccountRepository repository;
    private ImapEmailReader imapEmailReader;
    private EmailAccountService service;

    @BeforeEach
    void setUp() {
        repository = new InMemoryEmailAccountRepository();
        imapEmailReader = mock(ImapEmailReader.class);
        service = new EmailAccountService(repository, imapEmailReader);
    }

    @Test
    void addAccount_appliesDefaultsAndRunsConnectionTest() throws Exception {
        doNothing().when(imapEmailReader).testConnection(any());

        EmailAccountSaveResult result = service.addAccount(
                "Personal Gmail", "me@gmail.com", "app-pass", "imap.gmail.com",
                null, null, null, null, null, null
        );

        assertThat(result.connectionOk()).isTrue();
        assertThat(result.connectionError()).isNull();
        EmailAccount saved = result.account();
        assertThat(saved.port()).isEqualTo(993);
        assertThat(saved.ssl()).isTrue();
        assertThat(saved.timeoutSeconds()).isEqualTo(15);
        assertThat(saved.folders()).containsExactly("[Gmail]/All Mail");
        assertThat(saved.platforms()).containsExactly("SWIGGY", "AMAZON", "FLIPKART");
        assertThat(saved.enabled()).isTrue();
    }

    @Test
    void addAccount_savesAccountEvenWhenConnectionTestFails() throws Exception {
        doThrow(new AuthenticationFailedException("Invalid credentials"))
                .when(imapEmailReader).testConnection(any());

        EmailAccountSaveResult result = service.addAccount(
                "Personal Gmail", "me@gmail.com", "wrong-pass", "imap.gmail.com",
                null, null, null, null, null, null
        );

        assertThat(result.connectionOk()).isFalse();
        assertThat(result.connectionError()).contains("Invalid credentials");
        assertThat(repository.findByName("Personal Gmail")).isPresent();
    }

    @Test
    void addAccount_rejectsDuplicateName() {
        service.addAccount(
                "Personal Gmail", "me@gmail.com", "pass", "imap.gmail.com",
                null, null, null, null, null, false
        );

        assertThatThrownBy(() -> service.addAccount(
                "personal gmail", "other@gmail.com", "pass", "imap.gmail.com",
                null, null, null, null, null, false
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("already exists");
    }

    @Test
    void updateAccount_preservesPasswordWhenOmitted() throws Exception {
        doNothing().when(imapEmailReader).testConnection(any());

        service.addAccount(
                "Personal Gmail", "me@gmail.com", "secret-pass", "imap.gmail.com",
                null, null, null, null, null, true
        );

        EmailAccountSaveResult updated = service.updateAccount(
                "Personal Gmail", null, null, null, null,
                null, null, List.of("swiggy"), 25, null, null
        );

        assertThat(updated.account().password()).isEqualTo("secret-pass");
        assertThat(updated.account().platforms()).containsExactly("SWIGGY");
        assertThat(updated.account().timeoutSeconds()).isEqualTo(25);
        assertThat(updated.connectionOk()).isTrue();
    }

    @Test
    void deleteAccount_andTestConnection_workByNameOrId() throws Exception {
        doNothing().when(imapEmailReader).testConnection(any());

        EmailAccount saved = service.addAccount(
                "Personal Gmail", "me@gmail.com", "pass", "imap.gmail.com",
                null, null, null, null, null, true
        ).account();

        ConnectionTestResult testResult = service.testConnection(String.valueOf(saved.id()));
        assertThat(testResult.success()).isTrue();

        service.deleteAccount("Personal Gmail");
        assertThat(service.getAllAccounts()).isEmpty();
    }

    @Test
    void testConnection_whenAccountDisabled_skipsImapAndReturnsDisabledError() throws Exception {
        EmailAccount saved = service.addAccount(
                "Personal Gmail", "me@gmail.com", "pass", "imap.gmail.com",
                null, null, null, null, null, false
        ).account();

        ConnectionTestResult result = service.testConnection(saved);
        assertThat(result.success()).isFalse();
        assertThat(result.errorMessage()).contains("disabled");
        verify(imapEmailReader, never()).testConnection(any());
    }

    @Test
    void addAccount_andUpdateAccount_rejectInvalidEmailAddress() {
        assertThatThrownBy(() -> service.addAccount(
                "Personal Gmail", "not-an-email", "pass", "imap.gmail.com",
                null, null, null, null, null, false
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid email address");

        service.addAccount(
                "Personal Gmail", "me@gmail.com", "pass", "imap.gmail.com",
                null, null, null, null, null, false
        );

        assertThatThrownBy(() -> service.updateAccount(
                "Personal Gmail", null, null, null, null,
                "bad@domain", null, null, null, null, null
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid email address");
    }

    @Test
    void addAccount_rejectsInvalidFolderNames() {
        assertThatThrownBy(() -> service.addAccount(
                "Personal Gmail", "me@gmail.com", "pass", "imap.gmail.com",
                null, null, null, null, List.of("   "), false
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("valid folder name");

        assertThatThrownBy(() -> service.addAccount(
                "Personal Gmail", "me@gmail.com", "pass", "imap.gmail.com",
                null, null, null, null, List.of("INBOX\nBAD"), false
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid IMAP folder name");
    }

    @Test
    void suggestHost_mapsKnownDomains() {
        assertThat(EmailAccountService.suggestHost("user@gmail.com")).isEqualTo("imap.gmail.com");
        assertThat(EmailAccountService.suggestHost("user@outlook.com")).isEqualTo("outlook.office365.com");
        assertThat(EmailAccountService.suggestHost("user@yahoo.com")).isEqualTo("imap.mail.yahoo.com");
        assertThat(EmailAccountService.suggestHost("user@custom.org")).isNull();
    }
}
