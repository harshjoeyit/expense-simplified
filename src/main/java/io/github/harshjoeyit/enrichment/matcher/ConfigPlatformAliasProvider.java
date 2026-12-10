package io.github.harshjoeyit.enrichment.matcher;

import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Implementation of {@link PlatformAliasProvider} with built-in platform-to-alias defaults
 * or custom mappings for tests.
 */
@Component
public class ConfigPlatformAliasProvider implements PlatformAliasProvider {

    private static final Map<String, List<String>> DEFAULT_ALIASES = Map.of(
            "SWIGGY", List.of("SWIGGY", "INSTAMART"),
            "AMAZON", List.of("AMAZON", "AMZN", "ASSPL"),
            "FLIPKART", List.of("FLIPKART", "FKART")
    );

    private final Map<String, List<String>> aliases = new HashMap<>();

    public ConfigPlatformAliasProvider() {
        this(DEFAULT_ALIASES);
    }

    public ConfigPlatformAliasProvider(Map<String, List<String>> customAliases) {
        if (customAliases != null) {
            customAliases.forEach((k, v) -> {
                if (k != null && v != null) {
                    aliases.put(k.toUpperCase(Locale.ROOT),
                            v.stream().map(s -> s.toUpperCase(Locale.ROOT)).toList());
                }
            });
        }
    }

    @Override
    public List<String> getAliases(String platform) {
        if (platform == null) {
            return Collections.emptyList();
        }
        String key = platform.toUpperCase(Locale.ROOT);
        return aliases.getOrDefault(key, List.of(key));
    }
}
