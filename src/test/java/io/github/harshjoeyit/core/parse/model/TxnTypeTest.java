package io.github.harshjoeyit.core.parse.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TxnTypeTest {

    @Test
    @DisplayName("forDirection(CREDIT) returns only permitted credit types and excludes debit-only types")
    void forDirection_credit_returnsPermittedCreditTypes() {
        List<TxnType> creditTypes = TxnType.forDirection(TxnDirection.CREDIT);

        assertThat(creditTypes)
                .containsExactlyInAnyOrder(
                        TxnType.REFUND,
                        TxnType.SALARY,
                        TxnType.INTEREST,
                        TxnType.BORROW,
                        TxnType.LEND_REPAYMENT,
                        TxnType.SELF_ACCOUNT_TRANSFER,
                        TxnType.SWEEP_IN
                )
                .doesNotContain(
                        TxnType.PURCHASE,
                        TxnType.LEND,
                        TxnType.CREDIT_CARD_BILL_PAYMENT,
                        TxnType.BORROW_REPAYMENT,
                        TxnType.INVESTMENT,
                        TxnType.INTEREST_REV_ON_SWEEP_IN
                );
    }

    @Test
    @DisplayName("forDirection(DEBIT) returns only permitted debit types and excludes credit-only types")
    void forDirection_debit_returnsPermittedDebitTypes() {
        List<TxnType> debitTypes = TxnType.forDirection(TxnDirection.DEBIT);

        assertThat(debitTypes)
                .containsExactlyInAnyOrder(
                        TxnType.PURCHASE,
                        TxnType.CREDIT_CARD_BILL_PAYMENT,
                        TxnType.LEND,
                        TxnType.BORROW_REPAYMENT,
                        TxnType.SELF_ACCOUNT_TRANSFER,
                        TxnType.INVESTMENT,
                        TxnType.INTEREST_REV_ON_SWEEP_IN
                )
                .doesNotContain(
                        TxnType.REFUND,
                        TxnType.SALARY,
                        TxnType.INTEREST,
                        TxnType.BORROW,
                        TxnType.LEND_REPAYMENT,
                        TxnType.SWEEP_IN
                );
    }

    @Test
    @DisplayName("forDirection(null) falls back to all TxnType values")
    void forDirection_null_returnsAllTypes() {
        assertThat(TxnType.forDirection(null)).containsExactlyInAnyOrder(TxnType.values());
    }
}
