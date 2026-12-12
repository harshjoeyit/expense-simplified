package io.github.harshjoeyit.core.model;

import io.github.harshjoeyit.core.model.StatementType;
import lombok.Builder;

/**
 * @param id User provided identifier. Intended to be short. Ex - hdfc-sal-acc, hdfc-cc-mil
 */
@Builder
public record Instrument (
        String id,
        String description,
        String lastFourDigits,
        StatementType statementType,
        String userId
) {}
