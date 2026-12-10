package io.github.harshjoeyit.cli.command;

import io.github.harshjoeyit.cli.helper.TerminalPromptHelper;
import io.github.harshjoeyit.core.exception.DuplicateMappingRuleException;
import io.github.harshjoeyit.core.mapping.model.MappingRuleEntry;
import io.github.harshjoeyit.core.mapping.model.SaveRule.SaveRuleByType;
import io.github.harshjoeyit.core.model.TxnCategory;
import io.github.harshjoeyit.core.model.TxnType;
import io.github.harshjoeyit.service.MappingRuleService;
import org.jline.terminal.Terminal;
import org.jline.terminal.TerminalBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MappingRuleCommandsTest {

    @Mock
    private MappingRuleService mappingRuleService;

    @Mock
    private TerminalPromptHelper promptHelper;

    private MappingRuleCommands commands;

    @BeforeEach
    void setUp() throws Exception {
        commands = new MappingRuleCommands(mappingRuleService, promptHelper);

        Terminal terminal = TerminalBuilder.builder()
                .streams(new ByteArrayInputStream(new byte[0]), new ByteArrayOutputStream())
                .build();
        @SuppressWarnings("unchecked")
        ObjectProvider<Terminal> terminalProvider = Mockito.mock(ObjectProvider.class);
        lenient().when(terminalProvider.getObject()).thenReturn(terminal);
        ReflectionTestUtils.setField(commands, "terminalProvider", terminalProvider);
    }

    @Test
    void listRules_whenEmpty_returnsHelpMessage() {
        when(mappingRuleService.getAllRules(null)).thenReturn(List.of());

        String result = commands.listRules(null);

        assertThat(result).contains("No mapping rules found").contains("rule-add");
    }

    @Test
    void listRules_withRules_rendersTable() {
        when(mappingRuleService.getAllRules(null)).thenReturn(List.of(
                MappingRuleEntry.builder()
                        .id(1L)
                        .ruleType(SaveRuleByType.COUNTERPARTY_ID)
                        .ruleKey("TEST@SBI")
                        .txnType(TxnType.PURCHASE)
                        .txnCategory(TxnCategory.UTILITIES)
                        .autoReview(true)
                        .build(),
                MappingRuleEntry.builder()
                        .id(2L)
                        .ruleType(SaveRuleByType.COUNTERPARTY_NAME)
                        .ruleKey("SELF TRANSFER")
                        .txnType(TxnType.SELF_ACCOUNT_TRANSFER)
                        .txnCategory(null)
                        .autoReview(false)
                        .build()
        ));

        String result = commands.listRules(null);

        assertThat(result)
                .contains("TEST@SBI", "PURCHASE", "UTILITIES", "on")
                .contains("SELF TRANSFER", "SELF_ACCOUNT_TRANSFER", "-", "off");
    }

    @Test
    void addRule_withFlags_savesWithoutPrompting() {
        MappingRuleEntry saved = MappingRuleEntry.builder()
                .id(1L)
                .ruleType(SaveRuleByType.COUNTERPARTY_NAME)
                .ruleKey("SWIGGY")
                .txnType(TxnType.PURCHASE)
                .txnCategory(TxnCategory.DINE_OUT_OR_ORDER)
                .autoReview(true)
                .build();
        when(mappingRuleService.addRule(
                SaveRuleByType.COUNTERPARTY_NAME, "Swiggy", TxnType.PURCHASE, TxnCategory.DINE_OUT_OR_ORDER, true
        )).thenReturn(saved);

        String result = commands.addRule(
                SaveRuleByType.COUNTERPARTY_NAME, "Swiggy", TxnType.PURCHASE, TxnCategory.DINE_OUT_OR_ORDER, true
        );

        assertThat(result).contains("Rule added", "SWIGGY", "DINE_OUT_OR_ORDER", "[auto-resolve: on]");
        verifyNoInteractions(promptHelper);
    }

    @Test
    void addRule_withoutFlags_forNonPurchaseSkipsCategoryPrompt() {
        when(promptHelper.promptSelectSingleItem(eq("Match rule by:"), anyList(), anyInt(), any(), any(), any()))
                .thenReturn(Optional.of(SaveRuleByType.COUNTERPARTY_ID));
        when(promptHelper.promptString(eq("Counterparty ID or Name:"), isNull(), any(), any(), any()))
                .thenReturn(Optional.of("self@ybl"));
        when(promptHelper.promptSelectSingleItem(eq("Select transaction type:"), anyList(), anyInt(), any(), any(), any()))
                .thenReturn(Optional.of(TxnType.SELF_ACCOUNT_TRANSFER));
        when(promptHelper.promptString(eq("Auto-resolve matching transactions silently in future? (Y/n)"), eq("Y"), any(), any(), any()))
                .thenReturn(Optional.of("Y"));

        MappingRuleEntry saved = MappingRuleEntry.builder()
                .id(5L)
                .ruleType(SaveRuleByType.COUNTERPARTY_ID)
                .ruleKey("SELF@YBL")
                .txnType(TxnType.SELF_ACCOUNT_TRANSFER)
                .txnCategory(null)
                .autoReview(true)
                .build();
        when(mappingRuleService.addRule(
                SaveRuleByType.COUNTERPARTY_ID, "self@ybl", TxnType.SELF_ACCOUNT_TRANSFER, null, true
        )).thenReturn(saved);

        String result = commands.addRule(null, null, null, null, null);

        assertThat(result).contains("Rule added", "SELF@YBL", "SELF_ACCOUNT_TRANSFER");
        verify(promptHelper, never()).promptSelectSingleItem(eq("Select category:"), anyList(), anyInt(), any(), any(), any());
    }

    @Test
    void addRule_whenDuplicate_returnsWarning() {
        when(mappingRuleService.addRule(
                SaveRuleByType.COUNTERPARTY_ID, "test@sbi", TxnType.PURCHASE, TxnCategory.UTILITIES, true
        )).thenThrow(new DuplicateMappingRuleException("Rule already exists for counterparty ID: test@sbi"));

        String result = commands.addRule(
                SaveRuleByType.COUNTERPARTY_ID, "test@sbi", TxnType.PURCHASE, TxnCategory.UTILITIES, true
        );

        assertThat(result).contains("⚠").contains("already exists");
    }

    @Test
    void updateRule_withFlags_updatesAndReturnsSuccess() {
        MappingRuleEntry updated = MappingRuleEntry.builder()
                .id(1L)
                .ruleType(SaveRuleByType.COUNTERPARTY_NAME)
                .ruleKey("SWIGGY")
                .txnType(TxnType.PURCHASE)
                .txnCategory(TxnCategory.DINE_OUT_OR_ORDER)
                .autoReview(false)
                .build();
        when(mappingRuleService.updateRule(1L, TxnType.PURCHASE, TxnCategory.DINE_OUT_OR_ORDER, false))
                .thenReturn(updated);

        String result = commands.updateRule(1L, TxnType.PURCHASE, TxnCategory.DINE_OUT_OR_ORDER, false);

        assertThat(result).contains("Rule updated", "SWIGGY", "DINE_OUT_OR_ORDER", "[auto-resolve: off]");
    }

    @Test
    void deleteRule_withFlagAndInteractiveSelector_deletesRule() {
        String flagResult = commands.deleteRule(1L);
        verify(mappingRuleService).deleteRule(1L);
        assertThat(flagResult).contains("Deleted rule: [1]");

        when(mappingRuleService.getAllRules(null)).thenReturn(List.of(
                MappingRuleEntry.builder()
                        .id(2L)
                        .ruleType(SaveRuleByType.COUNTERPARTY_NAME)
                        .ruleKey("SWIGGY")
                        .txnType(TxnType.PURCHASE)
                        .txnCategory(TxnCategory.FOOD)
                        .autoReview(true)
                        .build()
        ));
        when(promptHelper.promptSelectSingleItem(eq("Select rule to delete:"), anyList(), anyInt(), any(), any(), any()))
                .thenReturn(Optional.of(2L));

        String interactiveResult = commands.deleteRule(null);
        verify(mappingRuleService).deleteRule(2L);
        assertThat(interactiveResult).contains("Deleted rule: [2]");
    }
}
