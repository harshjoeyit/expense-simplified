package io.github.harshjoeyit.service;

import io.github.harshjoeyit.core.exception.DuplicateMappingRuleException;
import io.github.harshjoeyit.core.mapping.model.MappingRuleEntry;
import io.github.harshjoeyit.core.mapping.repository.InMemoryMappingRuleRepository;
import io.github.harshjoeyit.core.mapping.model.SaveRule.SaveRuleByType;
import io.github.harshjoeyit.core.model.TxnCategory;
import io.github.harshjoeyit.core.model.TxnType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MappingRuleServiceTest {

    private InMemoryMappingRuleRepository repository;
    private MappingRuleService service;

    @BeforeEach
    void setUp() {
        repository = new InMemoryMappingRuleRepository();
        service = new MappingRuleService(repository);
    }

    @Test
    void addRule_savesRuleWithNormalizedKey() {
        MappingRuleEntry saved = service.addRule(
                SaveRuleByType.COUNTERPARTY_NAME,
                "  Swiggy   Bangalore ",
                TxnType.PURCHASE,
                TxnCategory.DINE_OUT_OR_ORDER,
                true
        );

        assertThat(saved.id()).isNotNull();
        assertThat(saved.ruleType()).isEqualTo(SaveRuleByType.COUNTERPARTY_NAME);
        assertThat(saved.ruleKey()).isEqualTo("SWIGGY BANGALORE");
        assertThat(saved.txnType()).isEqualTo(TxnType.PURCHASE);
        assertThat(saved.txnCategory()).isEqualTo(TxnCategory.DINE_OUT_OR_ORDER);
        assertThat(saved.autoReview()).isTrue();
    }

    @Test
    void addRule_whenNonPurchaseType_clearsCategoryToNull() {
        MappingRuleEntry saved = service.addRule(
                SaveRuleByType.COUNTERPARTY_ID,
                "self@ybl",
                TxnType.SELF_ACCOUNT_TRANSFER,
                TxnCategory.FOOD,
                true
        );

        assertThat(saved.txnType()).isEqualTo(TxnType.SELF_ACCOUNT_TRANSFER);
        assertThat(saved.txnCategory()).isNull();
    }

    @Test
    void addRule_whenPurchaseOrRefundWithoutCategory_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> service.addRule(
                SaveRuleByType.COUNTERPARTY_NAME, "Swiggy", TxnType.PURCHASE, null, true
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Category");

        assertThatThrownBy(() -> service.addRule(
                SaveRuleByType.COUNTERPARTY_NAME, "Amazon", TxnType.REFUND, null, false
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Category");
    }

    @Test
    void addRule_whenDuplicateKey_throwsDuplicateMappingRuleException() {
        service.addRule(SaveRuleByType.COUNTERPARTY_ID, "test@sbi", TxnType.PURCHASE, TxnCategory.UTILITIES, true);

        assertThatThrownBy(() -> service.addRule(
                SaveRuleByType.COUNTERPARTY_ID, "TEST@SBI", TxnType.PURCHASE, TxnCategory.FOOD, false
        ))
                .isInstanceOf(DuplicateMappingRuleException.class);
    }

    @Test
    void getAllRulesAndFilterByType_returnMatchingRules() {
        service.addRule(SaveRuleByType.COUNTERPARTY_ID, "test@sbi", TxnType.PURCHASE, TxnCategory.UTILITIES, true);
        service.addRule(SaveRuleByType.COUNTERPARTY_NAME, "Swiggy", TxnType.PURCHASE, TxnCategory.DINE_OUT_OR_ORDER, false);

        assertThat(service.getAllRules(null)).hasSize(2);
        List<MappingRuleEntry> idRules = service.getAllRules(SaveRuleByType.COUNTERPARTY_ID);
        assertThat(idRules).hasSize(1);
        assertThat(idRules.get(0).ruleKey()).isEqualTo("TEST@SBI");
    }

    @Test
    void updateRule_updatesExistingRuleAndValidatesCategoryRequirement() {
        MappingRuleEntry saved = service.addRule(
                SaveRuleByType.COUNTERPARTY_NAME, "Swiggy", TxnType.PURCHASE, TxnCategory.FOOD, false
        );

        MappingRuleEntry updated = service.updateRule(
                saved.id(), TxnType.PURCHASE, TxnCategory.DINE_OUT_OR_ORDER, true
        );
        assertThat(updated.txnCategory()).isEqualTo(TxnCategory.DINE_OUT_OR_ORDER);
        assertThat(updated.autoReview()).isTrue();

        MappingRuleEntry transferRule = service.addRule(
                SaveRuleByType.COUNTERPARTY_ID, "self@ybl", TxnType.SELF_ACCOUNT_TRANSFER, null, true
        );
        assertThatThrownBy(() -> service.updateRule(transferRule.id(), TxnType.REFUND, null, true))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Category");
    }

    @Test
    void deleteRule_removesRuleAndThrowsWhenNotFound() {
        MappingRuleEntry saved = service.addRule(
                SaveRuleByType.COUNTERPARTY_NAME, "Swiggy", TxnType.PURCHASE, TxnCategory.FOOD, false
        );

        service.deleteRule(saved.id());
        assertThat(service.findById(saved.id())).isEmpty();

        assertThatThrownBy(() -> service.deleteRule(999L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("999");
    }
}
