package io.github.harshjoeyit.core.mapping.repository;

import io.github.harshjoeyit.core.mapping.model.MappingRule;
import io.github.harshjoeyit.core.mapping.model.MappingRuleEntry;

import java.util.List;
import java.util.Optional;

public interface MappingRuleRepository {
    Optional<MappingRule> findByCounterpartyId(String counterpartyId);
    Optional<MappingRule> findByCounterpartyName(String counterpartyName);
    List<MappingRuleEntry> findAll();
    Optional<MappingRuleEntry> findById(Long id);

    void saveByCounterpartyId(String counterpartyId, MappingRule rule, boolean overwrite);
    default void saveByCounterpartyId(String counterpartyId, MappingRule rule) {
        saveByCounterpartyId(counterpartyId, rule, false);
    }

    void saveByCounterpartyName(String counterpartyName, MappingRule rule, boolean overwrite);
    default void saveByCounterpartyName(String counterpartyName, MappingRule rule) {
        saveByCounterpartyName(counterpartyName, rule, false);
    }

    void updateById(Long id, MappingRule rule);
    void deleteById(Long id);
}
