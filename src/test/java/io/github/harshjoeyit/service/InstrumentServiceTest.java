package io.github.harshjoeyit.service;

import io.github.harshjoeyit.core.model.StatementType;
import io.github.harshjoeyit.core.exception.DuplicateInstrumentException;
import io.github.harshjoeyit.core.model.FileType;
import io.github.harshjoeyit.core.model.Instrument;
import io.github.harshjoeyit.core.model.Statement;
import io.github.harshjoeyit.core.repository.InMemoryInstrumentRepository;
import io.github.harshjoeyit.core.repository.InMemoryStatementRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InstrumentServiceTest {

    private InMemoryInstrumentRepository instrumentRepository;
    private InMemoryStatementRepository statementRepository;
    private InstrumentService instrumentService;

    @BeforeEach
    void setUp() {
        instrumentRepository = new InMemoryInstrumentRepository();
        statementRepository = new InMemoryStatementRepository();
        instrumentService = new InstrumentService(instrumentRepository, statementRepository);
    }

    @Test
    void addInstrument_savesNewInstrumentAndTrimsFields() {
        Instrument saved = instrumentService.addInstrument(
                " hdfc-sal-acc ", StatementType.HDFC_ACC, " HDFC Salary Account ", " 1234 "
        );

        assertThat(saved.id()).isEqualTo("hdfc-sal-acc");
        assertThat(saved.statementType()).isEqualTo(StatementType.HDFC_ACC);
        assertThat(saved.description()).isEqualTo("HDFC Salary Account");
        assertThat(saved.lastFourDigits()).isEqualTo("1234");
        assertThat(instrumentRepository.findById("hdfc-sal-acc")).isPresent();
    }

    @Test
    void addInstrument_whenIdAlreadyExists_throwsDuplicateInstrumentException() {
        instrumentService.addInstrument("hdfc-acc", StatementType.HDFC_ACC, "Salary", null);

        assertThatThrownBy(() -> instrumentService.addInstrument("hdfc-acc", StatementType.HDFC_CC, "Other", null))
                .isInstanceOf(DuplicateInstrumentException.class)
                .hasMessageContaining("hdfc-acc");
    }

    @Test
    void addInstrument_whenRequiredFieldsMissing_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> instrumentService.addInstrument("  ", StatementType.HDFC_ACC, "Desc", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ID");

        assertThatThrownBy(() -> instrumentService.addInstrument("hdfc-acc", null, "Desc", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Statement type");

        assertThatThrownBy(() -> instrumentService.addInstrument("hdfc-acc", StatementType.HDFC_ACC, "  ", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Description");
    }

    @Test
    void addInstrument_andUpdateInstrument_rejectInvalidLastFourDigits() {
        assertThatThrownBy(() -> instrumentService.addInstrument("hdfc-acc", StatementType.HDFC_ACC, "HDFC", "sdsd"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("4 digits");

        assertThatThrownBy(() -> instrumentService.addInstrument("hdfc-acc", StatementType.HDFC_ACC, "HDFC", "12"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("4 digits");

        assertThatThrownBy(() -> instrumentService.addInstrument("hdfc-acc", StatementType.HDFC_ACC, "HDFC", "XXX1234"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("last 4 digits only");

        Instrument saved = instrumentService.addInstrument("hdfc-acc", StatementType.HDFC_ACC, "HDFC", "1234");
        assertThat(saved.lastFourDigits()).isEqualTo("1234");

        assertThatThrownBy(() -> instrumentService.updateInstrument("hdfc-acc", null, null, "gibberish"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("4 digits");
    }

    @Test
    void getAllInstruments_returnsSortedList() {
        instrumentService.addInstrument("scapia-cc", StatementType.SCAPIA_CC, "Scapia Card", null);
        instrumentService.addInstrument("hdfc-acc", StatementType.HDFC_ACC, "HDFC Account", null);

        List<Instrument> all = instrumentService.getAllInstruments();
        assertThat(all).extracting(Instrument::id).containsExactly("hdfc-acc", "scapia-cc");
    }

    @Test
    void updateInstrument_updatesDescriptionLastFourDigitsAndTypeWhenNoStatementsExist() {
        instrumentService.addInstrument("scapia-cc", StatementType.HDFC_CC, "Old Desc", "1111");

        Instrument updated = instrumentService.updateInstrument(
                "scapia-cc", StatementType.SCAPIA_CC, "Scapia Federal Card", "8118"
        );

        assertThat(updated.id()).isEqualTo("scapia-cc");
        assertThat(updated.statementType()).isEqualTo(StatementType.SCAPIA_CC);
        assertThat(updated.description()).isEqualTo("Scapia Federal Card");
        assertThat(updated.lastFourDigits()).isEqualTo("8118");
    }

    @Test
    void updateInstrument_allowsMetadataEditButBlocksStatementTypeChangeWhenStatementsExist() {
        instrumentService.addInstrument("hdfc-acc", StatementType.HDFC_ACC, "Old Desc", "1234");
        statementRepository.saveStatement(Statement.builder()
                .id(1L).fileType(FileType.DELIMITED).filePath("/tmp/a.csv").instrumentId("hdfc-acc").build());

        // Same statement type + metadata update succeeds
        Instrument metadataUpdated = instrumentService.updateInstrument(
                "hdfc-acc", StatementType.HDFC_ACC, "New Salary Desc", "9999"
        );
        assertThat(metadataUpdated.description()).isEqualTo("New Salary Desc");
        assertThat(metadataUpdated.lastFourDigits()).isEqualTo("9999");

        // Changing statement type fails
        assertThatThrownBy(() -> instrumentService.updateInstrument(
                "hdfc-acc", StatementType.HDFC_CC, "New Salary Desc", "9999"
        ))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("statement");
    }

    @Test
    void updateInstrument_whenNotFound_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> instrumentService.updateInstrument("missing", null, "Desc", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("missing");
    }

    @Test
    void deleteInstrument_removesUnusedInstrument() {
        instrumentService.addInstrument("typo-acc", StatementType.HDFC_ACC, "Mistake", null);

        instrumentService.deleteInstrument("typo-acc");

        assertThat(instrumentRepository.findById("typo-acc")).isEmpty();
    }

    @Test
    void deleteInstrument_blocksWhenStatementsExist() {
        instrumentService.addInstrument("hdfc-acc", StatementType.HDFC_ACC, "Salary", null);
        statementRepository.saveStatement(Statement.builder()
                .id(1L).fileType(FileType.DELIMITED).filePath("/tmp/a.csv").instrumentId("hdfc-acc").build());

        assertThatThrownBy(() -> instrumentService.deleteInstrument("hdfc-acc"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("1 statement");

        assertThat(instrumentRepository.findById("hdfc-acc")).isPresent();
    }

    @Test
    void deleteInstrument_whenNotFound_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> instrumentService.deleteInstrument("missing"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("missing");
    }
}
