package io.github.harshjoeyit.cli.command;

import io.github.harshjoeyit.core.model.NormalizedTransaction;
import io.github.harshjoeyit.split.model.SplitPostResult;
import io.github.harshjoeyit.split.model.SplitStatus;
import io.github.harshjoeyit.split.model.SplitStrategy;
import io.github.harshjoeyit.split.model.TransactionSplit;
import io.github.harshjoeyit.split.service.SplitService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SplitCommandsTest {

    @Mock
    private SplitService splitService;

    private SplitCommands splitCommands;

    @BeforeEach
    void setUp() {
        splitCommands = new SplitCommands(splitService);
    }

    @Test
    void split_whenNoPendingSplits_returnsNoPendingSplitsMessage() {
        when(splitService.getSplits(null, false, 10)).thenReturn(List.of());

        String result = splitCommands.split(10, null, false, null);

        assertThat(result).isEqualTo("No pending splits found.");
    }

    @Test
    void split_whenNoSplitsWithAllFlag_returnsNoSplitsMessage() {
        when(splitService.getSplits(null, true, 10)).thenReturn(List.of());

        String result = splitCommands.split(10, null, true, null);

        assertThat(result).isEqualTo("No splits found.");
    }

    @Test
    void split_withPendingSplits_rendersTableWithDetails() {
        Long splitId = 1L;
        Long txnId = 10L;
        LocalDateTime now = LocalDateTime.of(2026, 6, 21, 14, 30);

        TransactionSplit split = TransactionSplit.builder()
                .id(splitId)
                .transactionId(txnId)
                .friendId(1)
                .friendName("Ankit")
                .amount(250.00)
                .strategy(SplitStrategy.EQUAL)
                .status(SplitStatus.PENDING)
                .createdAt(now)
                .build();

        NormalizedTransaction txn = NormalizedTransaction.builder()
                .id(txnId)
                .counterparty("Amazon")
                .amount(500.00)
                .myShare(250.00)
                .userComment("Weekend shopping")
                .datetime(now)
                .build();

        when(splitService.getSplits(null, false, 10)).thenReturn(List.of(split));
        when(splitService.getTransaction(txnId)).thenReturn(Optional.of(txn));

        String result = splitCommands.split(10, null, false, null);

        assertThat(result).contains("Splits (1 shown):");
        assertThat(result).contains("Split ID");
        assertThat(result).contains("Txn ID");
        assertThat(result).contains("Txn Total (₹)");
        assertThat(result).contains("My Share (₹)");
        assertThat(result).contains("Split Amt (₹)");
        assertThat(result).contains("Comment");
        assertThat(result).contains(txnId.toString());
        assertThat(result).contains("Amazon");
        assertThat(result).contains("Ankit");
        assertThat(result).contains("₹500.00");
        assertThat(result).contains("₹250.00");
        assertThat(result).contains("EQUAL");
        assertThat(result).contains("PENDING");
        assertThat(result).contains("Weekend shopping");
    }

    @Test
    void split_withLongCounterpartyAndComments_truncatesAppropriately() {
        Long splitId = 1L;
        Long txnId = 10L;
        LocalDateTime now = LocalDateTime.of(2026, 6, 21, 14, 30);

        TransactionSplit split = TransactionSplit.builder()
                .id(splitId)
                .transactionId(txnId)
                .friendName("Ankit")
                .amount(100.00)
                .status(SplitStatus.PENDING)
                .build();

        NormalizedTransaction txn = NormalizedTransaction.builder()
                .id(txnId)
                .counterparty("VERY LONG MERCHANT NAME THAT EXCEEDS THIRTY TWO CHARS")
                .amount(300.00)
                .myShare(200.00)
                .reviewRemarks("This is a very long review comment that exceeds 32 characters")
                .datetime(now)
                .build();

        when(splitService.getSplits(null, false, 10)).thenReturn(List.of(split));
        when(splitService.getTransaction(txnId)).thenReturn(Optional.of(txn));

        String result = splitCommands.split(10, null, false, null);

        assertThat(result).contains("VERY LONG MERCHANT NAME THAT EX…");
        assertThat(result).contains("This is a very long review comm…");
    }

    @Test
    void split_withStatementFilter_filtersSplitsBelongingToStatement() {
        Long stmtId = 1L;
        Long txn1Id = 10L;

        NormalizedTransaction txn1 = NormalizedTransaction.builder()
                .id(txn1Id)
                .statementId(stmtId)
                .counterparty("Uber")
                .build();

        TransactionSplit split1 = TransactionSplit.builder()
                .id(100L)
                .transactionId(txn1Id)
                .friendName("Sachin")
                .amount(100.00)
                .status(SplitStatus.PENDING)
                .build();

        when(splitService.getSplits(stmtId, false, 10)).thenReturn(List.of(split1));
        when(splitService.getTransaction(txn1Id)).thenReturn(Optional.of(txn1));

        String result = splitCommands.split(10, stmtId, false, null);

        assertThat(result).contains("Splits (1 shown):");
        assertThat(result).contains("Sachin");
    }

    @Test
    void splitPost_batchMultipleIds_delegatesToServiceAndFormatsOutput() {
        TransactionSplit split1 = TransactionSplit.builder()
                .id(100L)
                .friendName("Ankit")
                .amount(150.00)
                .status(SplitStatus.POSTED)
                .build();
        TransactionSplit split2 = TransactionSplit.builder()
                .id(101L)
                .friendName("Sachin")
                .amount(200.00)
                .status(SplitStatus.POSTED)
                .build();

        when(splitService.markSplitsAsPosted(List.of(100L, 101L))).thenReturn(List.of(
                new SplitPostResult(100L, split1, SplitPostResult.Status.SUCCESS),
                new SplitPostResult(101L, split2, SplitPostResult.Status.SUCCESS)
        ));

        String result = splitCommands.splitPost("100,101");

        assertThat(result).contains("✓ Split 100 (Ankit owes ₹150.00) marked as POSTED");
        assertThat(result).contains("✓ Split 101 (Sachin owes ₹200.00) marked as POSTED");
    }

    @Test
    void split_withMarkPosted_delegatesToSplitPost() {
        Long splitId = 100L;
        TransactionSplit split = TransactionSplit.builder()
                .id(splitId)
                .friendName("Ankit")
                .amount(150.00)
                .status(SplitStatus.POSTED)
                .build();

        when(splitService.markSplitsAsPosted(List.of(splitId))).thenReturn(List.of(
                new SplitPostResult(splitId, split, SplitPostResult.Status.SUCCESS)
        ));

        String result = splitCommands.split(10, null, false, "100");

        assertThat(result).contains("✓ Split 100 (Ankit owes ₹150.00) marked as POSTED");
    }

    @Test
    void splitPost_spacesInBetweenCommas_parsesCleanly() {
        TransactionSplit split1 = TransactionSplit.builder()
                .id(100L)
                .friendName("Ankit")
                .amount(150.00)
                .status(SplitStatus.POSTED)
                .build();

        when(splitService.markSplitsAsPosted(List.of(100L, 101L))).thenReturn(List.of(
                new SplitPostResult(100L, split1, SplitPostResult.Status.SUCCESS),
                new SplitPostResult(101L, null, SplitPostResult.Status.NOT_FOUND)
        ));

        String result = splitCommands.splitPost("  100  ,   101  ");

        verify(splitService).markSplitsAsPosted(List.of(100L, 101L));
        assertThat(result).contains("✓ Split 100");
        assertThat(result).contains("⚠ Split not found with ID: 101");
    }

    @Test
    void splitPost_illFormattedMissingCommas_failsFastAndDoesNotCallService() {
        String result = splitCommands.splitPost("1,2 3,4");

        verify(splitService, never()).markSplitsAsPosted(any());
        assertThat(result).contains("⚠ Invalid split ID '2 3'");
        assertThat(result).contains("Expected comma-separated positive integers");
        assertThat(result).contains("No splits were modified.");
    }

    @Test
    void splitPost_nonNumericOrNegative_failsFastAndDoesNotCallService() {
        String result = splitCommands.splitPost("100,abc,102");

        verify(splitService, never()).markSplitsAsPosted(any());
        assertThat(result).contains("⚠ Invalid split ID 'abc'");
        assertThat(result).contains("No splits were modified.");
    }

    @Test
    void splitPost_duplicateIdsInInput_deduplicatesAndPassesUniqueList() {
        TransactionSplit split = TransactionSplit.builder()
                .id(100L)
                .friendName("Ankit")
                .amount(150.00)
                .status(SplitStatus.POSTED)
                .build();

        when(splitService.markSplitsAsPosted(List.of(100L))).thenReturn(List.of(
                new SplitPostResult(100L, split, SplitPostResult.Status.SUCCESS)
        ));

        String result = splitCommands.splitPost("100, 100, 100");

        verify(splitService).markSplitsAsPosted(List.of(100L));
        assertThat(result).contains("✓ Split 100 (Ankit owes ₹150.00) marked as POSTED");
    }

    @Test
    void splitPost_whenAlreadyPosted_returnsWarningMessage() {
        Long splitId = 100L;
        TransactionSplit split = TransactionSplit.builder()
                .id(splitId)
                .friendName("Ankit")
                .amount(150.00)
                .status(SplitStatus.POSTED)
                .build();

        when(splitService.markSplitsAsPosted(List.of(splitId))).thenReturn(List.of(
                new SplitPostResult(splitId, split, SplitPostResult.Status.ALREADY_POSTED)
        ));

        String result = splitCommands.splitPost("100");

        assertThat(result).contains("⚠ Split 100 (Ankit owes ₹150.00) is already marked as POSTED");
    }

    @Test
    void splitPost_whenSplitNotFound_returnsWarningMessage() {
        Long splitId = 999L;
        when(splitService.markSplitsAsPosted(List.of(splitId))).thenReturn(List.of(
                new SplitPostResult(splitId, null, SplitPostResult.Status.NOT_FOUND)
        ));

        String result = splitCommands.splitPost("999");

        assertThat(result).contains("⚠ Split not found with ID: 999");
    }
}
