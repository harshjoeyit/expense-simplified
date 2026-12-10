package io.github.harshjoeyit.cli.helper;

import org.jline.terminal.Terminal;
import org.springframework.core.io.ResourceLoader;
import org.springframework.shell.component.MultiItemSelector;
import org.springframework.shell.component.SingleItemSelector;
import org.springframework.shell.component.StringInput;
import org.springframework.shell.component.support.SelectorItem;
import org.springframework.shell.style.TemplateExecutor;
import org.springframework.stereotype.Component;

import java.io.PrintWriter;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.function.Supplier;

@Component
public class TerminalPromptHelper {

    private static final char[] SPINNER_CHARS = new char[]{'⠋', '⠙', '⠹', '⠸', '⠼', '⠴', '⠦', '⠧', '⠇', '⠏'};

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

    /**
     * Runs a blocking task in the background while displaying a terminal spinner,
     * falling back to direct execution when terminal is null.
     */
    public <T> T runWithSpinner(String label, Supplier<T> task, Terminal terminal) {
        if (terminal == null) {
            return task.get();
        }

        CompletableFuture<T> future = CompletableFuture.supplyAsync(task);
        PrintWriter writer = terminal.writer();
        int spinnerIdx = 0;

        while (!future.isDone()) {
            char spinner = SPINNER_CHARS[spinnerIdx % SPINNER_CHARS.length];
            writer.print(String.format("\r⏳ %s... [%c]   ", label, spinner));
            writer.flush();
            try {
                Thread.sleep(150);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            spinnerIdx++;
        }

        writer.print("\r                                                                       \r");
        writer.flush();

        try {
            return future.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException(e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException re) {
                throw re;
            }
            throw new RuntimeException(cause);
        }
    }
}
