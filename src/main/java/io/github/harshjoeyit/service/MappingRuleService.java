package io.github.harshjoeyit.service;

import io.github.harshjoeyit.core.mapping.model.MappingRule;
import io.github.harshjoeyit.core.mapping.model.MappingRuleEntry;
import io.github.harshjoeyit.core.mapping.repository.MappingRuleRepository;
import io.github.harshjoeyit.core.mapping.model.SaveRule.SaveRuleByType;
import io.github.harshjoeyit.core.model.TxnCategory;
import io.github.harshjoeyit.core.model.TxnType;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

@Slf4j
@Service
public class MappingRuleService {

    private final MappingRuleRepository mappingRuleRepository;

    public MappingRuleService(MappingRuleRepository mappingRuleRepository) {
        this.mappingRuleRepository = mappingRuleRepository;
    }

    public List<MappingRuleEntry> getAllRules(SaveRuleByType filterType) {
        List<MappingRuleEntry> all = mappingRuleRepository.findAll();
        if (filterType == null) {
            return all;
        }
        return all.stream()
                .filter(entry -> entry.ruleType() == filterType)
                .toList();
    }

    public Optional<MappingRuleEntry> findById(Long id) {
        return mappingRuleRepository.findById(id);
    }

    public MappingRuleEntry addRule(
            SaveRuleByType ruleType,
            String rawKey,
            TxnType txnType,
            TxnCategory txnCategory,
            boolean autoReview
    ) {
        if (ruleType == null) {
            throw new IllegalArgumentException("Rule match type is required");
        }
        if (rawKey == null || rawKey.isBlank()) {
            throw new IllegalArgumentException("Rule key cannot be blank");
        }
        if (txnType == null) {
            throw new IllegalArgumentException("Transaction type is required");
        }

        TxnCategory effectiveCategory = resolveEffectiveCategory(txnType, txnCategory);
        MappingRule rule = MappingRule.builder()
                .txnType(txnType)
                .txnCategory(effectiveCategory)
                .autoReview(autoReview)
                .build();

        String normalizedKey = normalizeKey(rawKey);
        switch (ruleType) {
            case COUNTERPARTY_ID -> mappingRuleRepository.saveByCounterpartyId(normalizedKey, rule, false);
            case COUNTERPARTY_NAME -> mappingRuleRepository.saveByCounterpartyName(normalizedKey, rule, false);
        }

        log.info("Added mapping rule: [type={}, key={}, txnType={}, category={}, autoReview={}]",
                ruleType, normalizedKey, txnType, effectiveCategory, autoReview);

        return mappingRuleRepository.findAll().stream()
                .filter(e -> e.ruleType() == ruleType && e.ruleKey().equals(normalizedKey))
                .findFirst()
                .orElse(MappingRuleEntry.builder()
                        .ruleType(ruleType)
                        .ruleKey(normalizedKey)
                        .txnType(txnType)
                        .txnCategory(effectiveCategory)
                        .autoReview(autoReview)
                        .build());
    }

    public MappingRuleEntry updateRule(Long id, TxnType newType, TxnCategory newCategory, Boolean newAutoReview) {
        if (id == null) {
            throw new IllegalArgumentException("Rule ID cannot be null");
        }

        MappingRuleEntry existing = mappingRuleRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Mapping rule not found with ID: " + id));

        TxnType targetType = newType != null ? newType : existing.txnType();
        TxnCategory candidateCategory = newCategory != null ? newCategory : existing.txnCategory();
        TxnCategory effectiveCategory = resolveEffectiveCategory(targetType, candidateCategory);
        boolean targetAutoReview = newAutoReview != null ? newAutoReview : existing.autoReview();

        MappingRule updatedRule = MappingRule.builder()
                .txnType(targetType)
                .txnCategory(effectiveCategory)
                .autoReview(targetAutoReview)
                .build();

        mappingRuleRepository.updateById(id, updatedRule);
        log.info("Updated mapping rule [id={}]: txnType={}, category={}, autoReview={}",
                id, targetType, effectiveCategory, targetAutoReview);

        return MappingRuleEntry.builder()
                .id(existing.id())
                .ruleType(existing.ruleType())
                .ruleKey(existing.ruleKey())
                .txnType(targetType)
                .txnCategory(effectiveCategory)
                .autoReview(targetAutoReview)
                .build();
    }

    public void deleteRule(Long id) {
        if (id == null) {
            throw new IllegalArgumentException("Rule ID cannot be null");
        }
        mappingRuleRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Mapping rule not found with ID: " + id));

        mappingRuleRepository.deleteById(id);
        log.info("Deleted mapping rule: [id={}]", id);
    }

    private TxnCategory resolveEffectiveCategory(TxnType txnType, TxnCategory category) {
        if (txnType.requiresCategory()) {
            if (category == null) {
                throw new IllegalArgumentException("Category is required for transaction type: " + txnType);
            }
            return category;
        }
        return null;
    }

    private String normalizeKey(String key) {
        return key.trim().replaceAll("\\s+", " ").toUpperCase();
    }
}
