package io.github.harshjoeyit.enrichment.model;

import java.time.LocalDateTime;
import java.util.List;

public record EmailAccount(
        Long id,
        String name,
        String host,
        int port,
        boolean ssl,
        String username,
        String password,
        List<String> platforms,
        int timeoutSeconds,
        List<String> folders,
        boolean enabled,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
    public static final int DEFAULT_PORT = 993;
    public static final boolean DEFAULT_SSL = true;
    public static final int DEFAULT_TIMEOUT_SECONDS = 15;
    public static final List<String> DEFAULT_FOLDERS = List.of("[Gmail]/All Mail");
    public static final List<String> DEFAULT_PLATFORMS = List.of("SWIGGY", "AMAZON", "FLIPKART");

    public EmailAccount withIdAndTimestamps(Long id, LocalDateTime createdAt, LocalDateTime updatedAt) {
        return new EmailAccount(id, name, host, port, ssl, username, password,
                platforms, timeoutSeconds, folders, enabled, createdAt, updatedAt);
    }
}
