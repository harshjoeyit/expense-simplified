package io.github.harshjoeyit.core.parse.bob.narration;

import io.github.harshjoeyit.core.parse.exception.MalformedNarrationException;
import io.github.harshjoeyit.core.parse.model.NarrationParseResult;

/**
 * Contract for Bank of Baroda account narration parsers.
 * Kept separate from {@code hdfc.narration.NarrationParser} so Spring does not auto-wire
 * BoB narration parsers into {@code HdfcAccountStatementParser}.
 */
public interface BobNarrationParser {
    boolean canParse(String narration);
    NarrationParseResult parse(String narration) throws MalformedNarrationException;
}
