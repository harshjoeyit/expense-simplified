package io.github.harshjoeyit.core.mapping.repository;

import io.github.harshjoeyit.core.exception.DuplicateMappingRuleException;
import io.github.harshjoeyit.core.mapping.model.MappingRule;
import io.github.harshjoeyit.core.mapping.model.MappingRuleEntry;
import io.github.harshjoeyit.core.mapping.model.SaveRule;
import io.github.harshjoeyit.core.model.TxnCategory;
import io.github.harshjoeyit.core.model.TxnType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InMemoryMappingRuleRepositoryTest {

    private InMemoryMappingRuleRepository repository;

    @BeforeEach
    void setUp() {
        repository = new InMemoryMappingRuleRepository();
    }

    @Test
    void findByCounterpartyId_withCaseAndWhitespaceDifferences_normalizesAndFindsRule() {
        MappingRule idRule = MappingRule.builder()
                .txnCategory(TxnCategory.UTILITIES)
                .txnType(TxnType.PURCHASE)
                .autoReview(true)
                .build();

        repository.saveByCounterpartyId("  1234567890-2@axl  ", idRule);

        Optional<MappingRule> match1 = repository.findByCounterpartyId("1234567890-2@AXL");
        assertThat(match1).isPresent().contains(idRule);

        Optional<MappingRule> match2 = repository.findByCounterpartyId("   1234567890-2@axl ");
        assertThat(match2).isPresent().contains(idRule);
    }

    @Test
    void findByCounterpartyName_withCaseAndInternalWhitespace_normalizesAndFindsRule() {
        MappingRule nameRule = MappingRule.builder()
                .txnCategory(TxnCategory.DINE_OUT_OR_ORDER)
                .txnType(TxnType.PURCHASE)
                .autoReview(false)
                .build();

        repository.saveByCounterpartyName("Swiggy Bangalore", nameRule);

        Optional<MappingRule> match1 = repository.findByCounterpartyName("SWIGGY BANGALORE");
        assertThat(match1).isPresent().contains(nameRule);

        Optional<MappingRule> match2 = repository.findByCounterpartyName("  swiggy    bangalore  ");
        assertThat(match2).isPresent().contains(nameRule);
    }

    @Test
    void saveAndFind_normalizesBothOnWriteAndOnRead() {
        MappingRule rule = MappingRule.builder()
                .txnCategory(TxnCategory.FOOD)
                .txnType(TxnType.PURCHASE)
                .autoReview(true)
                .build();

        repository.saveByCounterpartyName("  gayitri  ", rule);

        Optional<MappingRule> found = repository.findByCounterpartyName("GAYITRI");
        assertThat(found).isPresent().contains(rule);
    }

    @Test
    void findMethods_withNullOrBlank_returnsEmptyOptionalWithoutException() {
        assertThat(repository.findByCounterpartyId(null)).isEmpty();
        assertThat(repository.findByCounterpartyId("   ")).isEmpty();
        assertThat(repository.findByCounterpartyName(null)).isEmpty();
        assertThat(repository.findByCounterpartyName("")).isEmpty();
    }

    @Test
    void saveByCounterpartyName_whenDuplicateWithoutOverwrite_throwsDuplicateMappingRuleException() {
        MappingRule rule1 = MappingRule.builder().txnType(TxnType.PURCHASE).txnCategory(TxnCategory.FOOD).build();
        MappingRule rule2 = MappingRule.builder().txnType(TxnType.PURCHASE).txnCategory(TxnCategory.SHOPPING).build();

        repository.saveByCounterpartyName("Amazon", rule1);

        assertThatThrownBy(() -> repository.saveByCounterpartyName("Amazon", rule2))
                .isInstanceOf(DuplicateMappingRuleException.class)
                .hasMessageContaining("Rule already exists for counterparty name: Amazon");

        assertThatThrownBy(() -> repository.saveByCounterpartyName("Amazon", rule2, false))
                .isInstanceOf(DuplicateMappingRuleException.class);
    }

    @Test
    void saveByCounterpartyName_whenDuplicateWithOverwrite_updatesExistingRule() {
        MappingRule rule1 = MappingRule.builder().txnType(TxnType.PURCHASE).txnCategory(TxnCategory.FOOD).build();
        MappingRule rule2 = MappingRule.builder().txnType(TxnType.PURCHASE).txnCategory(TxnCategory.SHOPPING).build();

        repository.saveByCounterpartyName("Amazon", rule1);
        repository.saveByCounterpartyName("Amazon", rule2, true);

        Optional<MappingRule> updated = repository.findByCounterpartyName("Amazon");
        assertThat(updated).isPresent().contains(rule2);
    }

    @Test
    void saveByCounterpartyId_whenDuplicateWithoutOverwrite_throwsDuplicateMappingRuleException() {
        MappingRule rule1 = MappingRule.builder().txnType(TxnType.PURCHASE).txnCategory(TxnCategory.FOOD).build();
        MappingRule rule2 = MappingRule.builder().txnType(TxnType.PURCHASE).txnCategory(TxnCategory.SHOPPING).build();

        repository.saveByCounterpartyId("upi@okaxis", rule1);

        assertThatThrownBy(() -> repository.saveByCounterpartyId("upi@okaxis", rule2))
                .isInstanceOf(DuplicateMappingRuleException.class)
                .hasMessageContaining("Rule already exists for counterparty ID: upi@okaxis");

        assertThatThrownBy(() -> repository.saveByCounterpartyId("upi@okaxis", rule2, false))
                .isInstanceOf(DuplicateMappingRuleException.class);
    }

    @Test
    void saveByCounterpartyId_whenDuplicateWithOverwrite_updatesExistingRule() {
        MappingRule rule1 = MappingRule.builder().txnType(TxnType.PURCHASE).txnCategory(TxnCategory.FOOD).build();
        MappingRule rule2 = MappingRule.builder().txnType(TxnType.PURCHASE).txnCategory(TxnCategory.SHOPPING).build();

        repository.saveByCounterpartyId("upi@okaxis", rule1);
        repository.saveByCounterpartyId("upi@okaxis", rule2, true);

        Optional<MappingRule> updated = repository.findByCounterpartyId("upi@okaxis");
        assertThat(updated).isPresent().contains(rule2);
    }

    @Test
    void findAllFindByIdUpdateAndDelete_manageRuleEntries() {
        repository.saveByCounterpartyName("Swiggy", MappingRule.builder()
                .txnType(TxnType.PURCHASE).txnCategory(TxnCategory.FOOD).autoReview(false).build());
        repository.saveByCounterpartyId("test@sbi", MappingRule.builder()
                .txnType(TxnType.PURCHASE).txnCategory(TxnCategory.UTILITIES).autoReview(true).build());

        List<MappingRuleEntry> all = repository.findAll();
        assertThat(all).hasSize(2);
        assertThat(all).extracting(MappingRuleEntry::ruleKey)
                .containsExactly("SWIGGY", "TEST@SBI");
        assertThat(all).extracting(MappingRuleEntry::ruleType)
                .containsExactly(SaveRule.SaveRuleByType.COUNTERPARTY_NAME, SaveRule.SaveRuleByType.COUNTERPARTY_ID);

        MappingRuleEntry swiggy = all.stream()
                .filter(r -> r.ruleKey().equals("SWIGGY"))
                .findFirst()
                .orElseThrow();

        repository.updateById(swiggy.id(), MappingRule.builder()
                .txnType(TxnType.PURCHASE).txnCategory(TxnCategory.DINE_OUT_OR_ORDER).autoReview(true).build());

        Optional<MappingRuleEntry> updated = repository.findById(swiggy.id());
        assertThat(updated).isPresent();
        assertThat(updated.get().txnCategory()).isEqualTo(TxnCategory.DINE_OUT_OR_ORDER);
        assertThat(updated.get().autoReview()).isTrue();

        repository.deleteById(swiggy.id());
        assertThat(repository.findById(swiggy.id())).isEmpty();
        assertThat(repository.findByCounterpartyName("Swiggy")).isEmpty();
    }
}
