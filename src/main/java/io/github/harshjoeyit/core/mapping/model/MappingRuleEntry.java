package io.github.harshjoeyit.core.mapping.model;

import io.github.harshjoeyit.core.mapping.model.SaveRule.SaveRuleByType;
import io.github.harshjoeyit.core.model.TxnCategory;
import io.github.harshjoeyit.core.model.TxnType;
import lombok.Builder;

@Builder
public record MappingRuleEntry(
        Long id,
        SaveRuleByType ruleType,
        String ruleKey,
        TxnCategory txnCategory,
        TxnType txnType,
        boolean autoReview
) {
    public MappingRule toRule() {
        return MappingRule.builder()
                .txnCategory(txnCategory)
                .txnType(txnType)
                .autoReview(autoReview)
                .build();
    }
}
