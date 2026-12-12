package io.github.harshjoeyit.cli.command;

import io.github.harshjoeyit.cli.helper.TerminalPromptHelper;
import io.github.harshjoeyit.core.exception.DuplicateInstrumentException;
import io.github.harshjoeyit.core.model.Instrument;
import io.github.harshjoeyit.core.model.StatementType;
import io.github.harshjoeyit.service.InstrumentService;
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
class InstrumentCommandsTest {

    @Mock
    private InstrumentService instrumentService;

    @Mock
    private TerminalPromptHelper promptHelper;

    private InstrumentCommands instrumentCommands;

    @BeforeEach
    void setUp() throws Exception {
        instrumentCommands = new InstrumentCommands(instrumentService, promptHelper);

        Terminal terminal = TerminalBuilder.builder()
                .streams(new ByteArrayInputStream(new byte[0]), new ByteArrayOutputStream())
                .build();
        @SuppressWarnings("unchecked")
        ObjectProvider<Terminal> terminalProvider = Mockito.mock(ObjectProvider.class);
        lenient().when(terminalProvider.getObject()).thenReturn(terminal);
        ReflectionTestUtils.setField(instrumentCommands, "terminalProvider", terminalProvider);
    }

    @Test
    void listInstruments_whenEmpty_returnsHelpMessage() {
        when(instrumentService.getAllInstruments()).thenReturn(List.of());

        String result = instrumentCommands.listInstruments();

        assertThat(result).contains("No instruments found").contains("instrument-add");
    }

    @Test
    void listInstruments_withInstruments_rendersTable() {
        when(instrumentService.getAllInstruments()).thenReturn(List.of(
                Instrument.builder()
                        .id("hdfc-sal-acc")
                        .statementType(StatementType.HDFC_ACC)
                        .description("HDFC Salary")
                        .lastFourDigits("1234")
                        .build(),
                Instrument.builder()
                        .id("scapia-cc")
                        .statementType(StatementType.SCAPIA_CC)
                        .description("Scapia Card")
                        .build()
        ));

        String result = instrumentCommands.listInstruments();

        assertThat(result)
                .contains("hdfc-sal-acc", "HDFC_ACC", "HDFC Salary", "XXXX-XXXX-1234")
                .contains("scapia-cc", "SCAPIA_CC", "Scapia Card", "-");
    }

    @Test
    void addInstrument_withFlags_savesWithoutPrompting() {
        Instrument saved = Instrument.builder()
                .id("hdfc-sal-acc")
                .statementType(StatementType.HDFC_ACC)
                .description("HDFC Salary")
                .lastFourDigits("1234")
                .build();
        when(instrumentService.addInstrument("hdfc-sal-acc", StatementType.HDFC_ACC, "HDFC Salary", "1234"))
                .thenReturn(saved);

        String result = instrumentCommands.addInstrument("hdfc-sal-acc", StatementType.HDFC_ACC, "HDFC Salary", "1234");

        assertThat(result).contains("Instrument added", "hdfc-sal-acc", "HDFC_ACC");
        verifyNoInteractions(promptHelper);
    }

    @Test
    void addInstrument_withoutFlags_promptsInteractivelyIncludingStatementTypeDropdown() {
        when(promptHelper.promptString(eq("Instrument ID (e.g. hdfc-salary-acc):"), isNull(), any(), any(), any()))
                .thenReturn(Optional.of("scapia-cc"));
        when(promptHelper.promptSelectSingleItem(eq("Select statement type:"), anyList(), anyInt(), any(), any(), any()))
                .thenReturn(Optional.of(StatementType.SCAPIA_CC));
        when(promptHelper.promptString(eq("Description:"), isNull(), any(), any(), any()))
                .thenReturn(Optional.of("Scapia Federal Card"));
        when(promptHelper.promptString(eq("Last 4 digits (optional, e.g. 1234 — helps identify your card/account and unlock some PDFs):"), isNull(), any(), any(), any()))
                .thenReturn(Optional.of("8118"));

        Instrument saved = Instrument.builder()
                .id("scapia-cc")
                .statementType(StatementType.SCAPIA_CC)
                .description("Scapia Federal Card")
                .lastFourDigits("8118")
                .build();
        when(instrumentService.addInstrument("scapia-cc", StatementType.SCAPIA_CC, "Scapia Federal Card", "8118"))
                .thenReturn(saved);

        String result = instrumentCommands.addInstrument(null, null, null, null);

        assertThat(result).contains("Instrument added", "scapia-cc", "SCAPIA_CC");
    }

    @Test
    void addInstrument_whenIdAlreadyExistsInteractively_promptsAgainForDifferentId() {
        when(promptHelper.promptString(eq("Instrument ID (e.g. hdfc-salary-acc):"), isNull(), any(), any(), any()))
                .thenReturn(Optional.of("hdfc1"), Optional.of("hdfc2"));
        when(instrumentService.findById("hdfc1")).thenReturn(Optional.of(
                Instrument.builder().id("hdfc1").statementType(StatementType.HDFC_ACC).description("Old").build()));
        when(instrumentService.findById("hdfc2")).thenReturn(Optional.empty());
        when(promptHelper.promptSelectSingleItem(eq("Select statement type:"), anyList(), anyInt(), any(), any(), any()))
                .thenReturn(Optional.of(StatementType.HDFC_ACC));
        when(promptHelper.promptString(eq("Description:"), isNull(), any(), any(), any()))
                .thenReturn(Optional.of("HDFC 2"));
        when(promptHelper.promptString(eq("Last 4 digits (optional, e.g. 1234 — helps identify your card/account and unlock some PDFs):"), isNull(), any(), any(), any()))
                .thenReturn(Optional.empty());
        when(instrumentService.addInstrument("hdfc2", StatementType.HDFC_ACC, "HDFC 2", null))
                .thenReturn(Instrument.builder().id("hdfc2").statementType(StatementType.HDFC_ACC).description("HDFC 2").build());

        String result = instrumentCommands.addInstrument(null, null, null, null);

        assertThat(result).contains("Instrument added", "hdfc2");
    }

    @Test
    void addInstrument_whenDuplicate_returnsWarning() {
        when(instrumentService.addInstrument("hdfc-acc", StatementType.HDFC_ACC, "Salary", null))
                .thenThrow(new DuplicateInstrumentException("Instrument already exists with ID: hdfc-acc"));

        String result = instrumentCommands.addInstrument("hdfc-acc", StatementType.HDFC_ACC, "Salary", null);

        assertThat(result).contains("⚠").contains("already exists");
    }

    @Test
    void updateInstrument_withFlags_updatesAndReturnsSuccess() {
        Instrument updated = Instrument.builder()
                .id("hdfc-acc")
                .statementType(StatementType.HDFC_ACC)
                .description("Updated Salary")
                .lastFourDigits("9999")
                .build();
        when(instrumentService.updateInstrument("hdfc-acc", null, "Updated Salary", "9999"))
                .thenReturn(updated);

        String result = instrumentCommands.updateInstrument("hdfc-acc", null, "Updated Salary", "9999");

        assertThat(result).contains("Instrument updated", "hdfc-acc", "Updated Salary");
    }

    @Test
    void updateInstrument_whenTypeChangeBlocked_returnsWarning() {
        when(instrumentService.updateInstrument("hdfc-acc", StatementType.HDFC_CC, null, null))
                .thenThrow(new IllegalStateException("Cannot change statement type for 'hdfc-acc' because 1 statement(s) already exist."));

        String result = instrumentCommands.updateInstrument("hdfc-acc", StatementType.HDFC_CC, null, null);

        assertThat(result).contains("⚠").contains("Cannot change statement type");
    }

    @Test
    void deleteInstrument_withFlag_deletesAndReturnsSuccess() {
        String result = instrumentCommands.deleteInstrument("typo-acc");

        verify(instrumentService).deleteInstrument("typo-acc");
        assertThat(result).contains("Deleted instrument", "typo-acc");
    }

    @Test
    void deleteInstrument_whenBlockedByStatements_returnsWarning() {
        doThrow(new IllegalStateException("Cannot delete instrument 'hdfc-acc' because 2 statement(s) reference it."))
                .when(instrumentService).deleteInstrument("hdfc-acc");

        String result = instrumentCommands.deleteInstrument("hdfc-acc");

        assertThat(result).contains("⚠").contains("Cannot delete instrument");
    }

    @Test
    void deleteInstrument_withoutFlag_promptsSelector() {
        when(instrumentService.getAllInstruments()).thenReturn(List.of(
                Instrument.builder().id("typo-acc").statementType(StatementType.HDFC_ACC).description("Typo").build()
        ));
        when(promptHelper.promptSelectSingleItem(eq("Select instrument to delete:"), anyList(), anyInt(), any(), any(), any()))
                .thenReturn(Optional.of("typo-acc"));

        String result = instrumentCommands.deleteInstrument(null);

        verify(instrumentService).deleteInstrument("typo-acc");
        assertThat(result).contains("Deleted instrument", "typo-acc");
    }
}
