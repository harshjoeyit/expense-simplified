package io.github.harshjoeyit.cli.helper;

import io.github.harshjoeyit.core.model.NormalizedTransaction;
import io.github.harshjoeyit.core.model.TxnDirection;
import io.github.harshjoeyit.split.model.Friend;
import io.github.harshjoeyit.split.service.FriendService;
import io.github.harshjoeyit.split.service.SplitService;
import org.jline.terminal.Terminal;
import org.jline.terminal.TerminalBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.shell.component.support.SelectorItem;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SplitPromptHelperTest {

    @Mock
    private SplitService splitService;

    @Mock
    private FriendService friendService;

    @Mock
    private TerminalPromptHelper terminalPromptHelper;

    @Mock
    private OnboardingPromptHelper onboardingHelper;

    private SplitPromptHelper promptHelper;

    @BeforeEach
    void setUp() {
        promptHelper = new SplitPromptHelper(splitService, friendService, terminalPromptHelper, onboardingHelper);
    }

    private Terminal createTerminal(String input, ByteArrayOutputStream out) throws Exception {
        return TerminalBuilder.builder()
                .streams(new ByteArrayInputStream(input.getBytes()), out)
                .build();
    }

    @Test
    void promptSplit_whenCreditTransaction_printsWarningAndReturnsFalse() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Terminal terminal = createTerminal("", out);

        NormalizedTransaction txn = NormalizedTransaction.builder()
                .id(1L)
                .amount(100.0)
                .direction(TxnDirection.CREDIT)
                .build();

        boolean result = promptHelper.promptSplit(txn, terminal, null, null);

        assertThat(result).isFalse();
        assertThat(out.toString()).contains("⚠ Cannot split income/credit transaction");
        verifyNoInteractions(friendService);
        verifyNoInteractions(splitService);
    }

    @Test
    void promptSplit_whenNoFriendsConfigured_printsWarningAndReturnsFalse() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Terminal terminal = createTerminal("", out);

        NormalizedTransaction txn = NormalizedTransaction.builder()
                .id(1L)
                .amount(100.0)
                .direction(TxnDirection.DEBIT)
                .build();

        when(friendService.getAllFriends()).thenReturn(List.of());
        when(onboardingHelper.promptYesNo(anyString(), anyBoolean(), any(), any(), any())).thenReturn(false);

        boolean result = promptHelper.promptSplit(txn, terminal, null, null);

        assertThat(result).isFalse();
        assertThat(out.toString()).contains("⚠ No friends configured. Add friends using 'friend-add' command");
        verifyNoInteractions(splitService);
    }

    @Test
    void promptSplit_whenNoFriendsInitially_offersInlineAddFriend() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Terminal terminal = createTerminal("", out);

        NormalizedTransaction txn = NormalizedTransaction.builder()
                .id(1L)
                .amount(100.0)
                .direction(TxnDirection.DEBIT)
                .build();

        Friend alice = new Friend(1, "Alice", null);
        when(friendService.getAllFriends()).thenReturn(List.of(), List.of(alice));
        when(onboardingHelper.promptYesNo(anyString(), anyBoolean(), any(), any(), any())).thenReturn(true);
        when(terminalPromptHelper.promptSelectMultiItems(
                        anyString(), ArgumentMatchers.<SelectorItem<Friend>>anyList(), any(), any(), any()))
                .thenReturn(List.of(Friend.SELF));

        boolean result = promptHelper.promptSplit(txn, terminal, null, null);

        assertThat(result).isFalse();
        verify(onboardingHelper).promptAndAddFriend(any(), any(), any());
    }
}
