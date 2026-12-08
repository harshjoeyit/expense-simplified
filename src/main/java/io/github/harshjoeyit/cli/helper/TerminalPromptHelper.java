package io.github.harshjoeyit.cli.helper;

import org.jline.terminal.Terminal;
import org.springframework.core.io.ResourceLoader;
import org.springframework.shell.component.MultiItemSelector;
import org.springframework.shell.component.SingleItemSelector;
import org.springframework.shell.component.StringInput;
import org.springframework.shell.component.support.SelectorItem;
import org.springframework.shell.style.TemplateExecutor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

@Component
public class TerminalPromptHelper {

    public <T> Optional<T> promptSelectSingleItem(
            String title,
            List<SelectorItem<T>> items,
            int maxItems,
            Terminal terminal,
            ResourceLoader resourceLoader,
            TemplateExecutor templateExecutor) {

        if (terminal == null) {
            return Optional.empty();
        }

        SingleItemSelector<T, SelectorItem<T>> component = new SingleItemSelector<>(terminal, items, title, null);
        if (resourceLoader != null) {
            component.setResourceLoader(resourceLoader);
        }
        if (templateExecutor != null) {
            component.setTemplateExecutor(templateExecutor);
        }
        if (maxItems > 0) {
            component.setMaxItems(maxItems);
        }

        SingleItemSelector.SingleItemSelectorContext<T, SelectorItem<T>> context =
                component.run(SingleItemSelector.SingleItemSelectorContext.empty());
        return context.getResultItem().map(SelectorItem::getItem);
    }

    public <T> List<T> promptSelectMultiItems(
            String title,
            List<SelectorItem<T>> items,
            Terminal terminal,
            ResourceLoader resourceLoader,
            TemplateExecutor templateExecutor) {

        if (terminal == null) {
            return List.of();
        }

        MultiItemSelector<T, SelectorItem<T>> component = new MultiItemSelector<>(terminal, items, title, null);
        if (resourceLoader != null) {
            component.setResourceLoader(resourceLoader);
        }
        if (templateExecutor != null) {
            component.setTemplateExecutor(templateExecutor);
        }

        MultiItemSelector.MultiItemSelectorContext<T, SelectorItem<T>> context =
                component.run(MultiItemSelector.MultiItemSelectorContext.empty());
        return context.getResultItems() != null
                ? context.getResultItems().stream().map(SelectorItem::getItem).toList()
                : List.of();
    }

    public Optional<String> promptString(
            String title,
            String defaultValue,
            Terminal terminal,
            ResourceLoader resourceLoader,
            TemplateExecutor templateExecutor) {

        if (terminal == null) {
            return Optional.ofNullable(defaultValue);
        }

        return runStringInput(title, defaultValue, null, terminal, resourceLoader, templateExecutor);
    }

    /**
     * Prompts the user for a password with masked input, returning empty if cancelled or non-interactive.
     */
    public Optional<String> promptPassword(
            String title,
            Terminal terminal,
            ResourceLoader resourceLoader,
            TemplateExecutor templateExecutor) {

        if (terminal == null) {
            return Optional.empty();
        }

        return runStringInput(title, null, '*', terminal, resourceLoader, templateExecutor);
    }

    private Optional<String> runStringInput(
            String title,
            String defaultValue,
            Character maskCharacter,
            Terminal terminal,
            ResourceLoader resourceLoader,
            TemplateExecutor templateExecutor) {

        StringInput component = new StringInput(terminal, title, defaultValue);
        if (maskCharacter != null) {
            component.setMaskCharacter(maskCharacter);
        }
        if (resourceLoader != null) {
            component.setResourceLoader(resourceLoader);
        }
        if (templateExecutor != null) {
            component.setTemplateExecutor(templateExecutor);
        }

        StringInput.StringInputContext context = component.run(StringInput.StringInputContext.empty());
        String result = context.getResultValue();
        return Optional.ofNullable(result).filter(s -> !s.isBlank());
    }
}
