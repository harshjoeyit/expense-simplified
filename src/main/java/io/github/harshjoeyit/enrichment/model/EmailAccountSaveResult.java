package io.github.harshjoeyit.enrichment.model;

public record EmailAccountSaveResult(
        EmailAccount account,
        boolean connectionOk,
        String connectionError
) {
}
