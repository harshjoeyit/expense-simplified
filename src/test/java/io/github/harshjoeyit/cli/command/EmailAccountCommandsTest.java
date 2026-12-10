package io.github.harshjoeyit.cli.command;

import io.github.harshjoeyit.cli.helper.TerminalPromptHelper;
import io.github.harshjoeyit.enrichment.client.ImapEmailReader;
import io.github.harshjoeyit.enrichment.repository.InMemoryEmailAccountRepository;
import io.github.harshjoeyit.enrichment.service.EmailAccountService;
import jakarta.mail.AuthenticationFailedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class EmailAccountCommandsTest {

    private InMemoryEmailAccountRepository repository;
    private ImapEmailReader imapEmailReader;
    private EmailAccountCommands commands;

    @BeforeEach
    void setUp() {
        repository = new InMemoryEmailAccountRepository();
        imapEmailReader = mock(ImapEmailReader.class);
        EmailAccountService service = new EmailAccountService(repository, imapEmailReader);
        commands = new EmailAccountCommands(service, new TerminalPromptHelper());
    }

    @Test
    void listEmailAccounts_whenEmpty_returnsHint() {
        assertThat(commands.listEmailAccounts()).contains("No email accounts found");
    }

    @Test
    void addAndListEmailAccounts_showsCheckboxesAndMasksPassword() throws Exception {
        doNothing().when(imapEmailReader).testConnection(any());

        String addOut = commands.addEmailAccount(
                "Personal Gmail", "me@gmail.com", "secret-app-pass", "imap.gmail.com",
                null, null, null, null, null, "true"
        );
        assertThat(addOut)
                .contains("✓ Added email account: Personal Gmail (me@gmail.com)")
                .contains("✓ Connection test succeeded");

        commands.addEmailAccount(
                "Work Mail", "me@work.com", "secret-2", "imap.work.com",
                null, null, "AMAZON", null, null, "false"
        );

        String listOut = commands.listEmailAccounts();
        assertThat(listOut)
                .contains("Personal Gmail")
                .contains("  ✅")
                .contains("  ❌")
                .doesNotContain("secret-app-pass")
                .doesNotContain("secret-2");
    }

    @Test
    void addEmailAccount_whenConnectionFails_warnsUser() throws Exception {
        doThrow(new AuthenticationFailedException("Invalid credentials"))
                .when(imapEmailReader).testConnection(any());

        String out = commands.addEmailAccount(
                "Personal Gmail", "me@gmail.com", "bad-pass", "imap.gmail.com",
                null, null, null, null, null, "true"
        );

        assertThat(out)
                .contains("✓ Added email account: Personal Gmail (me@gmail.com)")
                .contains("⚠ Connection test failed: Invalid credentials");
    }

    @Test
    void updateDeleteAndTestEmailAccount_workEndToEnd() throws Exception {
        doNothing().when(imapEmailReader).testConnection(any());

        commands.addEmailAccount(
                "Personal Gmail", "me@gmail.com", "pass", "imap.gmail.com",
                null, null, null, null, null, "true"
        );

        String updateOut = commands.updateEmailAccount(
                "Personal Gmail", null, null, null, null,
                null, null, "SWIGGY,FLIPKART", 20, null, "false"
        );
        assertThat(updateOut)
                .contains("✓ Updated email account: Personal Gmail")
                .contains("disabled")
                .contains("email-account-update --account \"Personal Gmail\" --enabled true");

        String testOut = commands.testEmailAccount("Personal Gmail");
        assertThat(testOut).contains("is disabled");

        commands.updateEmailAccount(
                "Personal Gmail", null, null, null, null,
                null, null, null, null, null, "true"
        );
        String enabledTestOut = commands.testEmailAccount("Personal Gmail");
        assertThat(enabledTestOut).contains("✓ Connection succeeded for 'Personal Gmail'");

        String deleteOut = commands.deleteEmailAccount("Personal Gmail");
        assertThat(deleteOut).contains("✓ Deleted email account: Personal Gmail");
        assertThat(commands.listEmailAccounts()).contains("No email accounts found");
    }

    @Test
    void testEmailAccount_whenDisabled_failsWithoutConnectingAndShowsEnableHint() throws Exception {
        commands.addEmailAccount(
                "Personal Gmail", "me@gmail.com", "pass", "imap.gmail.com",
                null, null, null, null, null, "false"
        );

        String testOut = commands.testEmailAccount("Personal Gmail");
        assertThat(testOut)
                .contains("is disabled")
                .contains("email-account-update --account \"Personal Gmail\" --enabled true");
        verify(imapEmailReader, never()).testConnection(any());
    }
}
