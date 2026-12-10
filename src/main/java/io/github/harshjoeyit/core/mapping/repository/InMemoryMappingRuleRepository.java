package io.github.harshjoeyit.core.mapping.repository;

import io.github.harshjoeyit.core.exception.DuplicateMappingRuleException;
import io.github.harshjoeyit.core.mapping.model.MappingRule;
import io.github.harshjoeyit.core.mapping.model.MappingRuleEntry;
import io.github.harshjoeyit.core.mapping.model.SaveRule.SaveRuleByType;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

@Slf4j
@Repository
@ConditionalOnProperty(name = "app.persistence", havingValue = "in-memory")
public class InMemoryMappingRuleRepository implements MappingRuleRepository {

    private final Map<Long, MappingRuleEntry> rulesById = new ConcurrentHashMap<>();
    private final AtomicLong idSequence = new AtomicLong(1);

    @Override
    public Optional<MappingRule> findByCounterpartyId(String counterpartyId) {
        return findByTypeAndKey(SaveRuleByType.COUNTERPARTY_ID, counterpartyId).map(MappingRuleEntry::toRule);
    }

    @Override
    public Optional<MappingRule> findByCounterpartyName(String counterpartyName) {
        return findByTypeAndKey(SaveRuleByType.COUNTERPARTY_NAME, counterpartyName).map(MappingRuleEntry::toRule);
    }

    @Override
    public List<MappingRuleEntry> findAll() {
        return rulesById.values().stream()
                .sorted(Comparator.comparing(MappingRuleEntry::ruleKey)
                        .thenComparing(r -> r.ruleType().name()))
                .toList();
    }

    @Override
    public Optional<MappingRuleEntry> findById(Long id) {
        if (id == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(rulesById.get(id));
    }

    @Override
    public void saveByCounterpartyId(String counterpartyId, MappingRule rule, boolean overwrite) {
        saveRule(SaveRuleByType.COUNTERPARTY_ID, counterpartyId, rule, overwrite,
                "Rule already exists for counterparty ID: " + counterpartyId);
    }

    @Override
    public void saveByCounterpartyName(String counterpartyName, MappingRule rule, boolean overwrite) {
        saveRule(SaveRuleByType.COUNTERPARTY_NAME, counterpartyName, rule, overwrite,
                "Rule already exists for counterparty name: " + counterpartyName);
    }

    @Override
    public void updateById(Long id, MappingRule rule) {
        if (id == null || rule == null) {
            return;
        }
        rulesById.computeIfPresent(id, (key, existing) -> MappingRuleEntry.builder()
                .id(existing.id())
                .ruleType(existing.ruleType())
                .ruleKey(existing.ruleKey())
                .txnCategory(rule.txnCategory())
                .txnType(rule.txnType())
                .autoReview(rule.autoReview())
                .build());
    }

    @Override
    public void deleteById(Long id) {
        if (id != null) {
            rulesById.remove(id);
        }
    }

    private void saveRule(SaveRuleByType ruleType, String rawKey, MappingRule rule, boolean overwrite, String dupMsg) {
        String normalizedKey = normalize(rawKey);
        if (normalizedKey.isBlank() || rule == null) {
            return;
        }
        Optional<MappingRuleEntry> existing = findByTypeAndKey(ruleType, normalizedKey);
        if (existing.isPresent()) {
            if (!overwrite) {
                throw new DuplicateMappingRuleException(dupMsg);
            }
            updateById(existing.get().id(), rule);
            return;
        }
        long id = idSequence.getAndIncrement();
        rulesById.put(id, MappingRuleEntry.builder()
                .id(id)
                .ruleType(ruleType)
                .ruleKey(normalizedKey)
                .txnCategory(rule.txnCategory())
                .txnType(rule.txnType())
                .autoReview(rule.autoReview())
                .build());
    }

    private Optional<MappingRuleEntry> findByTypeAndKey(SaveRuleByType ruleType, String rawKey) {
        String normalizedKey = normalize(rawKey);
        if (normalizedKey.isBlank()) {
            return Optional.empty();
        }
        return rulesById.values().stream()
                .filter(entry -> entry.ruleType() == ruleType && entry.ruleKey().equals(normalizedKey))
                .findFirst();
    }

    private String normalize(String key) {
        if (key == null) {
            return "";
        }
        return key.trim().replaceAll("\\s+", " ").toUpperCase();
    }
}
