package io.github.harshjoeyit.cli.command;

import io.github.harshjoeyit.cli.helper.TerminalPromptHelper;
import io.github.harshjoeyit.core.exception.DuplicateInstrumentException;
import io.github.harshjoeyit.core.model.Instrument;
import io.github.harshjoeyit.core.model.StatementType;
import io.github.harshjoeyit.service.InstrumentService;
import lombok.extern.slf4j.Slf4j;
import org.jline.terminal.Terminal;
import org.springframework.core.io.ResourceLoader;
import org.springframework.shell.command.annotation.Command;
import org.springframework.shell.command.annotation.Option;
import org.springframework.shell.component.support.SelectorItem;
import org.springframework.shell.standard.AbstractShellComponent;
import org.springframework.shell.style.TemplateExecutor;
import org.springframework.shell.table.ArrayTableModel;
import org.springframework.shell.table.BorderStyle;
import org.springframework.shell.table.TableBuilder;
import org.springframework.shell.table.TableModel;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

@Slf4j
@Command(group = "Instrument Commands")
public class InstrumentCommands extends AbstractShellComponent {

    private final InstrumentService instrumentService;
    private final TerminalPromptHelper promptHelper;

    public InstrumentCommands(InstrumentService instrumentService, TerminalPromptHelper promptHelper) {
        this.instrumentService = instrumentService;
        this.promptHelper = promptHelper;
    }

    @Command(
            command = "instruments",
            alias = "instrument",
            description = "List all configured instruments"
    )
    public String listInstruments() {
        List<Instrument> instruments = instrumentService.getAllInstruments();
        if (instruments.isEmpty()) {
            return "No instruments found. Use 'instrument-add' to add one.";
        }
        return renderInstrumentsTable(instruments);
    }

    @Command(
            command = "instrument-add",
            description = "Add a new bank account or credit card instrument"
    )
    public String addInstrument(
            @Option(longNames = "id", shortNames = 'i', description = "Unique short ID (e.g. hdfc-sal-acc)") String id,
            @Option(longNames = "type", shortNames = 't', description = "Statement type (HDFC_ACC, HDFC_CC, SCAPIA_CC, ICICI_CC, BOB_ACC)") StatementType type,
            @Option(longNames = "description", shortNames = 'd', description = "Account or card description") String description,
            @Option(longNames = "last-four-digits", shortNames = 'm', description = "Last 4 digits (optional, e.g. 1234)") String lastFourDigits
    ) {
        try {
            boolean interactive = isBlank(id) || type == null || isBlank(description);

            String targetId;
            if (!isBlank(id)) {
                targetId = id.trim();
                if (instrumentService.findById(targetId).isPresent()) {
                    return "⚠ Instrument already exists with ID: " + targetId;
                }
            } else {
                targetId = promptUniqueInstrumentId();
                if (isBlank(targetId)) {
                    return "⚠ Instrument ID cannot be blank";
                }
            }

            StatementType targetType = type != null
                    ? type
                    : promptStatementType("Select statement type:").orElse(null);
            if (targetType == null) {
                return "⚠ Statement type is required";
            }

            String targetDescription = !isBlank(description)
                    ? description
                    : promptString("Description:", null).orElse(null);
            if (isBlank(targetDescription)) {
                return "⚠ Description cannot be blank";
            }

            String targetLastFourDigits = lastFourDigits;
            if (interactive && targetLastFourDigits == null) {
                targetLastFourDigits = promptValidLastFourDigits(null);
            }

            Instrument saved = instrumentService.addInstrument(targetId, targetType, targetDescription, targetLastFourDigits);
            return String.format("✓ Instrument added: [%s] %s (%s)%s",
                    saved.id(),
                    saved.description(),
                    saved.statementType(),
                    saved.lastFourDigits() != null ? " - " + saved.lastFourDigits() : "");
        } catch (IllegalArgumentException | DuplicateInstrumentException e) {
            return "⚠ " + e.getMessage();
        }
    }

    @Command(
            command = "instrument-update",
            description = "Update an existing instrument (ID cannot be changed)"
    )
    public String updateInstrument(
            @Option(longNames = "id", shortNames = 'i', description = "Existing instrument ID") String id,
            @Option(longNames = "type", shortNames = 't', description = "New statement type (only if no statements imported)") StatementType type,
            @Option(longNames = "description", shortNames = 'd', description = "New description") String description,
            @Option(longNames = "last-four-digits", shortNames = 'm', description = "New last 4 digits (e.g. 1234)") String lastFourDigits
    ) {
        try {
            boolean interactive = isBlank(id);
            String targetId = !isBlank(id)
                    ? id
                    : promptSelectInstrument("Select instrument to update:").orElse(null);
            if (isBlank(targetId)) {
                return "⚠ No instrument selected";
            }

            StatementType targetType = type;
            String targetDescription = description;
            String targetLastFourDigits = lastFourDigits;

            if (interactive) {
                Optional<Instrument> optExisting = instrumentService.findById(targetId);
                if (optExisting.isEmpty()) {
                    return "⚠ Instrument not found with ID: " + targetId;
                }
                Instrument existing = optExisting.get();

                if (targetDescription == null) {
                    targetDescription = promptString("Description:", existing.description()).orElse(existing.description());
                }
                if (targetLastFourDigits == null) {
                    targetLastFourDigits = promptValidLastFourDigits(existing.lastFourDigits());
                }
                if (targetType == null && instrumentService.getStatementCount(targetId) == 0) {
                    targetType = promptStatementType("Select statement type:").orElse(existing.statementType());
                }
            }

            Instrument updated = instrumentService.updateInstrument(targetId, targetType, targetDescription, targetLastFourDigits);
            return String.format("✓ Instrument updated: [%s] %s (%s)%s",
                    updated.id(),
                    updated.description(),
                    updated.statementType(),
                    updated.lastFourDigits() != null ? " - " + updated.lastFourDigits() : "");
        } catch (IllegalArgumentException | IllegalStateException e) {
            return "⚠ " + e.getMessage();
        }
    }

    @Command(
            command = "instrument-delete",
            description = "Delete an unused instrument by ID"
    )
    public String deleteInstrument(
            @Option(longNames = "id", shortNames = 'i', description = "Instrument ID to delete") String id
    ) {
        try {
            String targetId = !isBlank(id)
                    ? id
                    : promptSelectInstrument("Select instrument to delete:").orElse(null);
            if (isBlank(targetId)) {
                return "⚠ No instrument selected";
            }

            instrumentService.deleteInstrument(targetId);
            return String.format("✓ Deleted instrument: %s", targetId.trim());
        } catch (IllegalArgumentException | IllegalStateException e) {
            return "⚠ " + e.getMessage();
        }
    }

    private String promptUniqueInstrumentId() {
        Terminal terminal = safeGetTerminal();
        while (true) {
            String entered = promptString("Instrument ID (e.g. hdfc-salary-acc):", null).orElse(null);
            if (isBlank(entered)) {
                return null;
            }
            String trimmed = entered.trim();
            if (instrumentService.findById(trimmed).isPresent()) {
                if (terminal != null) {
                    terminal.writer().println(String.format(
                            "⚠ Instrument already exists with ID: %s. Please enter a different ID.", trimmed));
                    terminal.flush();
                } else {
                    return trimmed;
                }
                continue;
            }
            return trimmed;
        }
    }

    private String promptValidLastFourDigits(String defaultValue) {
        Terminal terminal = safeGetTerminal();
        while (true) {
            String entered = promptString(
                    "Last 4 digits (optional, e.g. 1234 — helps identify your card/account and unlock some PDFs):", defaultValue)
                    .orElse(null);
            if (isBlank(entered)) {
                return null;
            }
            try {
                return InstrumentService.validateLastFourDigits(entered);
            } catch (IllegalArgumentException e) {
                if (terminal != null) {
                    terminal.writer().println("⚠ " + e.getMessage());
                    terminal.flush();
                } else {
                    return entered.trim();
                }
            }
        }
    }

    private Optional<String> promptString(String title, String defaultValue) {
        return promptHelper.promptString(
                title, defaultValue, safeGetTerminal(), safeGetResourceLoader(), safeGetTemplateExecutor()
        );
    }

    private Optional<StatementType> promptStatementType(String title) {
        List<SelectorItem<StatementType>> items = Arrays.stream(StatementType.values())
                .map(type -> SelectorItem.of(type.getDisplayLabel(), type))
                .toList();
        return promptHelper.promptSelectSingleItem(
                title, items, items.size(), safeGetTerminal(), safeGetResourceLoader(), safeGetTemplateExecutor()
        );
    }

    private Optional<String> promptSelectInstrument(String title) {
        List<Instrument> instruments = instrumentService.getAllInstruments();
        if (instruments.isEmpty()) {
            return Optional.empty();
        }
        List<SelectorItem<String>> items = instruments.stream()
                .map(inst -> SelectorItem.of(
                        String.format("%s (%s) - %s", inst.id(), inst.statementType(), inst.description()),
                        inst.id()))
                .toList();
        return promptHelper.promptSelectSingleItem(
                title, items, Math.min(items.size(), 10), safeGetTerminal(), safeGetResourceLoader(), safeGetTemplateExecutor()
        );
    }

    private ResourceLoader safeGetResourceLoader() {
        try {
            return getResourceLoader();
        } catch (Exception e) {
            return null;
        }
    }

    private TemplateExecutor safeGetTemplateExecutor() {
        try {
            return getTemplateExecutor();
        } catch (Exception e) {
            return null;
        }
    }

    private Terminal safeGetTerminal() {
        try {
            return getTerminal();
        } catch (Exception e) {
            return null;
        }
    }

    private String renderInstrumentsTable(List<Instrument> instruments) {
        String[][] data = new String[instruments.size() + 1][4];
        data[0] = new String[]{"ID", "Statement Type", "Description", "Last 4 Digits"};

        for (int i = 0; i < instruments.size(); i++) {
            Instrument inst = instruments.get(i);
            data[i + 1] = new String[]{
                    inst.id(),
                    inst.statementType() != null ? inst.statementType().name() : "-",
                    inst.description() != null ? inst.description() : "-",
                    inst.lastFourDigits() != null ? formatMaskedNumber(inst.statementType(), inst.lastFourDigits()) : "-"
            };
        }

        TableModel model = new ArrayTableModel(data);
        TableBuilder tableBuilder = new TableBuilder(model);
        tableBuilder.addFullBorder(BorderStyle.fancy_light);
        return tableBuilder.build().render(120);
    }

    private static String formatMaskedNumber(StatementType type, String lastFourDigits) {
        if (lastFourDigits == null || lastFourDigits.isBlank()) {
            return "-";
        }
        String trimmed = lastFourDigits.trim();
        if (!trimmed.matches("^\\d{4}$")) {
            return trimmed;
        }
        if (type != null && type.name().endsWith("_CC")) {
            return "XXXX-XXXX-XXXX-" + trimmed;
        }
        return "XXXX-XXXX-" + trimmed;
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
