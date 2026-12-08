package io.github.harshjoeyit.cli.helper;

import org.jline.terminal.Terminal;
import org.jline.terminal.TerminalBuilder;
import org.junit.jupiter.api.Test;
import org.springframework.shell.component.support.SelectorItem;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class TerminalPromptHelperTest {

    private final TerminalPromptHelper helper = new TerminalPromptHelper();

    @Test
    void promptSelectSingleItem_whenTerminalIsNull_returnsEmpty() {
        Optional<String> result = helper.promptSelectSingleItem("Select:", List.of(), 5, null, null, null);
        assertThat(result).isEmpty();
    }

    @Test
    void promptSelectMultiItems_whenTerminalIsNull_returnsEmptyList() {
        List<String> result = helper.promptSelectMultiItems("Select:", List.of(), null, null, null);
        assertThat(result).isEmpty();
    }

    @Test
    void promptString_whenTerminalIsNull_returnsDefaultValue() {
        Optional<String> result = helper.promptString("Input:", "defaultVal", null, null, null);
        assertThat(result).contains("defaultVal");
    }

    @Test
    void promptString_whenTerminalIsNullAndDefaultValueNull_returnsEmpty() {
        Optional<String> result = helper.promptString("Input:", null, null, null, null);
        assertThat(result).isEmpty();
    }

    @Test
    void promptPassword_whenTerminalIsNull_returnsEmpty() {
        Optional<String> result = helper.promptPassword("Password:", null, null, null);
        assertThat(result).isEmpty();
    }
}
