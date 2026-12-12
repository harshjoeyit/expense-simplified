package io.github.harshjoeyit.core.repository;

import io.github.harshjoeyit.core.model.StatementType;
import io.github.harshjoeyit.core.model.Instrument;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class InMemoryInstrumentRepositoryTest {

    private InMemoryInstrumentRepository repository;

    @BeforeEach
    void setUp() {
        repository = new InMemoryInstrumentRepository();
    }

    @Test
    void saveAndFindById_returnsSavedInstrument() {
        Instrument instrument = Instrument.builder()
                .id("hdfc-acc")
                .description("HDFC Salary")
                .lastFourDigits("1234")
                .statementType(StatementType.HDFC_ACC)
                .build();

        repository.saveInstrument(instrument);

        Optional<Instrument> found = repository.findById("hdfc-acc");
        assertThat(found).isPresent().contains(instrument);
    }

    @Test
    void findAll_returnsInstrumentsSortedById() {
        repository.saveInstrument(Instrument.builder()
                .id("z-card")
                .description("Z Card")
                .statementType(StatementType.SCAPIA_CC)
                .build());
        repository.saveInstrument(Instrument.builder()
                .id("a-acc")
                .description("A Account")
                .statementType(StatementType.HDFC_ACC)
                .build());

        List<Instrument> all = repository.findAll();
        assertThat(all).extracting(Instrument::id).containsExactly("a-acc", "z-card");
    }

    @Test
    void deleteById_removesInstrument() {
        repository.saveInstrument(Instrument.builder()
                .id("temp-acc")
                .description("Temp")
                .statementType(StatementType.HDFC_ACC)
                .build());

        repository.deleteById("temp-acc");

        assertThat(repository.findById("temp-acc")).isEmpty();
    }
}
