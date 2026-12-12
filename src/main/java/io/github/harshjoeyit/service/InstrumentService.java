package io.github.harshjoeyit.service;

import io.github.harshjoeyit.core.model.StatementType;
import io.github.harshjoeyit.core.exception.DuplicateInstrumentException;
import io.github.harshjoeyit.core.model.Instrument;
import io.github.harshjoeyit.core.repository.InstrumentRepository;
import io.github.harshjoeyit.core.repository.StatementRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

@Slf4j
@Service
public class InstrumentService {

    private final InstrumentRepository instrumentRepository;
    private final StatementRepository statementRepository;

    public InstrumentService(InstrumentRepository instrumentRepository, StatementRepository statementRepository) {
        this.instrumentRepository = instrumentRepository;
        this.statementRepository = statementRepository;
    }

    public Optional<StatementType> getStatementType(String instrumentId) {
        return findById(instrumentId).map(Instrument::statementType);
    }

    public Optional<Instrument> findById(String instrumentId) {
        if (instrumentId == null || instrumentId.isBlank()) {
            return Optional.empty();
        }
        return instrumentRepository.findById(instrumentId.trim());
    }

    public List<Instrument> getAllInstruments() {
        return instrumentRepository.findAll();
    }

    public long getStatementCount(String instrumentId) {
        if (instrumentId == null || instrumentId.isBlank()) {
            return 0;
        }
        return statementRepository.countByInstrumentId(instrumentId.trim());
    }

    public Instrument addInstrument(String id, StatementType statementType, String description, String lastFourDigits) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Instrument ID cannot be blank");
        }
        if (statementType == null) {
            throw new IllegalArgumentException("Statement type is required");
        }
        if (description == null || description.isBlank()) {
            throw new IllegalArgumentException("Description cannot be blank");
        }

        String trimmedId = id.trim();
        if (instrumentRepository.findById(trimmedId).isPresent()) {
            throw new DuplicateInstrumentException("Instrument already exists with ID: " + trimmedId);
        }

        String validatedLastFour = validateLastFourDigits(lastFourDigits);

        Instrument instrument = Instrument.builder()
                .id(trimmedId)
                .statementType(statementType)
                .description(description.trim())
                .lastFourDigits(validatedLastFour)
                .build();

        instrumentRepository.saveInstrument(instrument);
        log.info("Added instrument: [id={}, type={}]", instrument.id(), instrument.statementType());
        return instrument;
    }

    public Instrument updateInstrument(String id, StatementType newType, String newDescription, String newLastFourDigits) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Instrument ID cannot be blank");
        }

        String trimmedId = id.trim();
        Instrument existing = instrumentRepository.findById(trimmedId)
                .orElseThrow(() -> new IllegalArgumentException("Instrument not found with ID: " + trimmedId));

        StatementType targetType = newType != null ? newType : existing.statementType();
        if (targetType != existing.statementType()) {
            long statementCount = statementRepository.countByInstrumentId(trimmedId);
            if (statementCount > 0) {
                throw new IllegalStateException(String.format(
                        "Cannot change statement type for '%s' because %d statement(s) already exist. Please create a new instrument instead.",
                        trimmedId, statementCount));
            }
        }

        String targetDescription = (newDescription != null && !newDescription.isBlank())
                ? newDescription.trim()
                : existing.description();
        String targetLastFourDigits = newLastFourDigits != null
                ? validateLastFourDigits(newLastFourDigits)
                : existing.lastFourDigits();

        Instrument updated = Instrument.builder()
                .id(existing.id())
                .statementType(targetType)
                .description(targetDescription)
                .lastFourDigits(targetLastFourDigits)
                .userId(existing.userId())
                .build();

        instrumentRepository.saveInstrument(updated);
        log.info("Updated instrument: [id={}, type={}]", updated.id(), updated.statementType());
        return updated;
    }

    public void deleteInstrument(String id) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Instrument ID cannot be blank");
        }

        String trimmedId = id.trim();
        instrumentRepository.findById(trimmedId)
                .orElseThrow(() -> new IllegalArgumentException("Instrument not found with ID: " + trimmedId));

        long statementCount = statementRepository.countByInstrumentId(trimmedId);
        if (statementCount > 0) {
            throw new IllegalStateException(String.format(
                    "Cannot delete instrument '%s' because %d statement(s) reference it. Please keep it for history and create a new instrument if needed.",
                    trimmedId, statementCount));
        }

        instrumentRepository.deleteById(trimmedId);
        log.info("Deleted instrument: [id={}]", trimmedId);
    }

    public static String validateLastFourDigits(String value) {
        String trimmed = trimToNull(value);
        if (trimmed == null) {
            return null;
        }
        if (!trimmed.matches("^\\d{4}$")) {
            throw new IllegalArgumentException(
                    "Please enter the last 4 digits only (for example: 1234)");
        }
        return trimmed;
    }

    private static String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
