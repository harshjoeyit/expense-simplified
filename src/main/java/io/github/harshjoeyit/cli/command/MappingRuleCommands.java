package io.github.harshjoeyit.cli.command;

import io.github.harshjoeyit.cli.helper.TerminalPromptHelper;
import io.github.harshjoeyit.core.exception.DuplicateMappingRuleException;
import io.github.harshjoeyit.core.mapping.model.MappingRuleEntry;
import io.github.harshjoeyit.core.mapping.model.SaveRule.SaveRuleByType;
import io.github.harshjoeyit.core.model.TxnCategory;
import io.github.harshjoeyit.core.model.TxnType;
import io.github.harshjoeyit.service.MappingRuleService;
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
@Command(group = "Mapping Rule Commands")
public class MappingRuleCommands extends AbstractShellComponent {

    private final MappingRuleService mappingRuleService;
    private final TerminalPromptHelper promptHelper;

    public MappingRuleCommands(MappingRuleService mappingRuleService, TerminalPromptHelper promptHelper) {
        this.mappingRuleService = mappingRuleService;
        this.promptHelper = promptHelper;
    }

    @Command(
            command = "rules",
            alias = "rule",
            description = "List all configured mapping rules"
    )
    public String listRules(
            @Option(longNames = "by", shortNames = 'b', description = "Filter by rule match type (COUNTERPARTY_ID, COUNTERPARTY_NAME)") SaveRuleByType by
    ) {
        List<MappingRuleEntry> rules = mappingRuleService.getAllRules(by);
        if (rules.isEmpty()) {
            return "No mapping rules found. Use 'rule-add' or press [r] during 'review' to add one.";
        }
        return renderRulesTable(rules);
    }

    @Command(
            command = "rule-add",
            description = "Add a new transaction mapping rule"
    )
    public String addRule(
            @Option(longNames = "by", shortNames = 'b', description = "Match by COUNTERPARTY_ID or COUNTERPARTY_NAME") SaveRuleByType by,
            @Option(longNames = "key", shortNames = 'k', description = "Counterparty ID or Name") String key,
            @Option(longNames = "type", shortNames = 't', description = "Transaction type") TxnType type,
            @Option(longNames = "category", shortNames = 'c', description = "Transaction category (required for PURCHASE/REFUND)") TxnCategory category,
            @Option(longNames = "auto-review", shortNames = 'a', description = "Auto-resolve matching transactions (true/false)") Boolean autoReview
    ) {
        try {
            boolean interactive = by == null || isBlank(key) || type == null;

            SaveRuleByType targetBy = by != null ? by : promptRuleMatchBy().orElse(null);
            if (targetBy == null) {
                return "⚠ Rule match type is required";
            }

            String targetKey = !isBlank(key)
                    ? key
                    : promptString("Counterparty ID or Name:", null).orElse(null);
            if (isBlank(targetKey)) {
                return "⚠ Rule key cannot be blank";
            }

            TxnType targetType = type != null ? type : promptTxnType().orElse(null);
            if (targetType == null) {
                return "⚠ Transaction type is required";
            }

            TxnCategory targetCategory = null;
            if (targetType.requiresCategory()) {
                if (category != null) {
                    targetCategory = category;
                } else {
                    interactive = true;
                    targetCategory = promptTxnCategory().orElse(null);
                }
                if (targetCategory == null) {
                    return "⚠ Category is required for transaction type: " + targetType;
                }
            }

            boolean targetAutoReview;
            if (autoReview != null) {
                targetAutoReview = autoReview;
            } else if (interactive) {
                targetAutoReview = promptAutoResolve(true);
            } else {
                targetAutoReview = true;
            }

            MappingRuleEntry saved = mappingRuleService.addRule(
                    targetBy, targetKey, targetType, targetCategory, targetAutoReview
            );
            return formatSavedRule("✓ Rule added", saved);
        } catch (IllegalArgumentException | DuplicateMappingRuleException e) {
            return "⚠ " + e.getMessage();
        }
    }

    @Command(
            command = "rule-update",
            description = "Update an existing mapping rule by ID"
    )
    public String updateRule(
            @Option(longNames = "id", shortNames = 'i', description = "Mapping rule ID") Long id,
            @Option(longNames = "type", shortNames = 't', description = "New transaction type") TxnType type,
            @Option(longNames = "category", shortNames = 'c', description = "New transaction category") TxnCategory category,
            @Option(longNames = "auto-review", shortNames = 'a', description = "Auto-resolve matching transactions (true/false)") Boolean autoReview
    ) {
        try {
            boolean interactive = id == null;
            Long targetId = id != null ? id : promptSelectRule("Select rule to update:").orElse(null);
            if (targetId == null) {
                return "⚠ No rule selected";
            }

            TxnType targetType = type;
            TxnCategory targetCategory = category;
            Boolean targetAutoReview = autoReview;

            if (interactive) {
                Optional<MappingRuleEntry> optExisting = mappingRuleService.findById(targetId);
                if (optExisting.isEmpty()) {
                    return "⚠ Mapping rule not found with ID: " + targetId;
                }
                MappingRuleEntry existing = optExisting.get();

                if (targetType == null) {
                    targetType = promptTxnType().orElse(existing.txnType());
                }
                if (targetType.requiresCategory() && targetCategory == null) {
                    targetCategory = promptTxnCategory().orElse(existing.txnCategory());
                }
                if (targetAutoReview == null) {
                    targetAutoReview = promptAutoResolve(existing.autoReview());
                }
            }

            MappingRuleEntry updated = mappingRuleService.updateRule(
                    targetId, targetType, targetCategory, targetAutoReview
            );
            return formatSavedRule("✓ Rule updated", updated);
        } catch (IllegalArgumentException e) {
            return "⚠ " + e.getMessage();
        }
    }

    @Command(
            command = "rule-delete",
            description = "Delete a mapping rule by ID"
    )
    public String deleteRule(
            @Option(longNames = "id", shortNames = 'i', description = "Mapping rule ID to delete") Long id
    ) {
        try {
            Long targetId = id != null ? id : promptSelectRule("Select rule to delete:").orElse(null);
            if (targetId == null) {
                return "⚠ No rule selected";
            }

            mappingRuleService.deleteRule(targetId);
            return String.format("✓ Deleted rule: [%d]", targetId);
        } catch (IllegalArgumentException e) {
            return "⚠ " + e.getMessage();
        }
    }

    private String formatSavedRule(String prefix, MappingRuleEntry entry) {
        String categoryPart = entry.txnCategory() != null ? " / " + entry.txnCategory().name() : "";
        String autoResolveTag = entry.autoReview() ? "[auto-resolve: on]" : "[auto-resolve: off]";
        return String.format("%s: [%d] %s (%s) -> %s%s %s",
                prefix, entry.id(), entry.ruleKey(), entry.ruleType(), entry.txnType(), categoryPart, autoResolveTag);
    }

    private Optional<SaveRuleByType> promptRuleMatchBy() {
        List<SelectorItem<SaveRuleByType>> items = List.of(
                SelectorItem.of("Counterparty ID (UPI ID, e.g. test@sbi)", SaveRuleByType.COUNTERPARTY_ID),
                SelectorItem.of("Counterparty Name (e.g. SWIGGY)", SaveRuleByType.COUNTERPARTY_NAME)
        );
        return promptHelper.promptSelectSingleItem(
                "Match rule by:", items, items.size(), safeGetTerminal(), safeGetResourceLoader(), safeGetTemplateExecutor()
        );
    }

    private Optional<TxnType> promptTxnType() {
        List<SelectorItem<TxnType>> items = Arrays.stream(TxnType.values())
                .map(t -> SelectorItem.of(t.name(), t))
                .toList();
        return promptHelper.promptSelectSingleItem(
                "Select transaction type:", items, 8, safeGetTerminal(), safeGetResourceLoader(), safeGetTemplateExecutor()
        );
    }

    private Optional<TxnCategory> promptTxnCategory() {
        List<SelectorItem<TxnCategory>> items = Arrays.stream(TxnCategory.values())
                .map(c -> SelectorItem.of(c.name(), c))
                .toList();
        return promptHelper.promptSelectSingleItem(
                "Select category:", items, 8, safeGetTerminal(), safeGetResourceLoader(), safeGetTemplateExecutor()
        );
    }

    private Optional<Long> promptSelectRule(String title) {
        List<MappingRuleEntry> rules = mappingRuleService.getAllRules(null);
        if (rules.isEmpty()) {
            return Optional.empty();
        }
        List<SelectorItem<Long>> items = rules.stream()
                .map(r -> SelectorItem.of(
                        String.format("[%d] %s (%s) -> %s%s",
                                r.id(), r.ruleKey(), r.ruleType(), r.txnType(),
                                r.txnCategory() != null ? " / " + r.txnCategory() : ""),
                        r.id()))
                .toList();
        return promptHelper.promptSelectSingleItem(
                title, items, Math.min(items.size(), 10), safeGetTerminal(), safeGetResourceLoader(), safeGetTemplateExecutor()
        );
    }

    private boolean promptAutoResolve(boolean defaultYes) {
        String defaultVal = defaultYes ? "Y" : "n";
        Optional<String> choice = promptString(
                "Auto-resolve matching transactions silently in future? (Y/n)", defaultVal
        );
        return choice
                .map(s -> {
                    String trimmed = s.trim();
                    return !trimmed.equalsIgnoreCase("n") && !trimmed.equalsIgnoreCase("no");
                })
                .orElse(defaultYes);
    }

    private Optional<String> promptString(String title, String defaultValue) {
        return promptHelper.promptString(
                title, defaultValue, safeGetTerminal(), safeGetResourceLoader(), safeGetTemplateExecutor()
        );
    }

    private String renderRulesTable(List<MappingRuleEntry> rules) {
        String[][] data = new String[rules.size() + 1][6];
        data[0] = new String[]{"ID", "Match By", "Key", "Type", "Category", "Auto-Resolve"};

        for (int i = 0; i < rules.size(); i++) {
            MappingRuleEntry r = rules.get(i);
            data[i + 1] = new String[]{
                    String.valueOf(r.id()),
                    r.ruleType() != null ? r.ruleType().name() : "-",
                    r.ruleKey() != null ? r.ruleKey() : "-",
                    r.txnType() != null ? r.txnType().name() : "-",
                    r.txnCategory() != null ? r.txnCategory().name() : "-",
                    r.autoReview() ? "on" : "off"
            };
        }

        TableModel model = new ArrayTableModel(data);
        TableBuilder tableBuilder = new TableBuilder(model);
        tableBuilder.addFullBorder(BorderStyle.fancy_light);
        return tableBuilder.build().render(140);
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

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
