package io.github.harshjoeyit.cli.command;

import io.github.harshjoeyit.settings.model.AppSetting;
import io.github.harshjoeyit.settings.service.SettingsService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.shell.command.annotation.Command;
import org.springframework.shell.command.annotation.Option;
import org.springframework.shell.table.AbsoluteWidthSizeConstraints;
import org.springframework.shell.table.ArrayTableModel;
import org.springframework.shell.table.BorderStyle;
import org.springframework.shell.table.CellMatchers;
import org.springframework.shell.table.TableBuilder;
import org.springframework.shell.table.TableModel;
import org.springframework.shell.table.TextWrapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Slf4j
@Command(group = "Settings Commands")
public class SettingsCommands {

    private final SettingsService settingsService;

    public SettingsCommands(SettingsService settingsService) {
        this.settingsService = settingsService;
    }

    @Command(
            command = "settings",
            alias = "setting-list",
            description = "List all application settings"
    )
    public String listSettings() {
        List<AppSetting> settings = settingsService.getAllSettings();
        if (settings.isEmpty()) {
            return "No settings found. Use 'setting-set --key <key> --value <value>' to configure one.";
        }
        return renderSettingsTable(settings);
    }

    @Command(
            command = "setting-set",
            description = "Set an application setting"
    )
    public String setSetting(
            @Option(longNames = "key", shortNames = 'k', required = true, description = "Setting key (e.g. default_export_dir, currency_symbol)") String key,
            @Option(longNames = "value", shortNames = 'v', required = true, description = "Setting value") String value
    ) {
        try {
            settingsService.setSetting(key, value);
            return String.format("✓ Setting '%s' set to '%s'", key, value);
        } catch (IllegalArgumentException e) {
            return "⚠ " + e.getMessage();
        }
    }

    @Command(
            command = "setting-get",
            description = "Get an application setting value"
    )
    public String getSetting(
            @Option(longNames = "key", shortNames = 'k', required = true, description = "Setting key") String key
    ) {
        if (key == null || key.isBlank()) {
            return "⚠ Setting key must not be blank";
        }
        Optional<String> value = settingsService.getSetting(key);
        if (value.isEmpty()) {
            return "⚠ Setting not found: " + key;
        }
        return value.get();
    }

    private String renderSettingsTable(List<AppSetting> settings) {
        String[][] data = new String[settings.size() + 1][3];
        data[0] = new String[]{"Key", "Value", "Description"};

        for (int i = 0; i < settings.size(); i++) {
            AppSetting s = settings.get(i);
            String displayVal = (s.settingValue() != null && !s.settingValue().isBlank())
                    ? s.settingValue()
                    : "(not set)";
            data[i + 1] = new String[]{
                    s.settingKey(),
                    displayVal,
                    s.description() != null ? s.description() : ""
            };
        }

        TableModel model = new ArrayTableModel(data);
        TableBuilder tableBuilder = new TableBuilder(model);
        tableBuilder.addFullBorder(BorderStyle.fancy_light);
        tableBuilder.on(CellMatchers.column(0)).addSizer(new AbsoluteWidthSizeConstraints(35));
        tableBuilder.on(CellMatchers.column(1))
                .addSizer(new AbsoluteWidthSizeConstraints(40))
                .addWrapper(new PathAwareTextWrapper());
        return tableBuilder.build().render(140);
    }

    private static class PathAwareTextWrapper implements TextWrapper {
        @Override
        public String[] wrap(String[] text, int width) {
            List<String> result = new ArrayList<>();
            for (String raw : text) {
                if (raw == null) {
                    continue;
                }
                String line = raw;
                while (line.length() > width) {
                    int breakIdx = -1;
                    for (int i = width; i >= 1; i--) {
                        char c = line.charAt(i - 1);
                        if (c == '/' || c == '\\' || c == ' ' || c == '-') {
                            breakIdx = i;
                            break;
                        }
                    }
                    if (breakIdx <= 0) {
                        breakIdx = width;
                    }
                    result.add(line.substring(0, breakIdx));
                    line = line.substring(breakIdx);
                }
                result.add(line);
            }
            return result.toArray(new String[0]);
        }
    }
}
