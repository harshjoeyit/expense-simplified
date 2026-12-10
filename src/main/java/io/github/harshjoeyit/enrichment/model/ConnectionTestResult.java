package io.github.harshjoeyit.enrichment.model;

public record ConnectionTestResult(
        boolean success,
        String errorMessage
) { }
