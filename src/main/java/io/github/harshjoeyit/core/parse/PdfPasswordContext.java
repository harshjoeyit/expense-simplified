package io.github.harshjoeyit.core.parse;

import java.time.LocalDate;
import java.util.Optional;

public record PdfPasswordContext(
        String userName,
        LocalDate dob,
        String last4Digits
) {
    public Optional<String> first4Letters() {
        if (userName == null) {
            return Optional.empty();
        }
        String letters = userName.replaceAll("[^a-zA-Z]", "");
        if (letters.length() < 4) {
            return Optional.empty();
        }
        return Optional.of(letters.substring(0, 4));
    }
}
