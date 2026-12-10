package io.github.harshjoeyit.core.parse.model;

/**
 * Denotes the accounting / financial nature of this transaction. Ex - an expense, income, asset transfer, or debt.
 */
public enum TxnType {
    PURCHASE,                       // Category: FOOD, SHOPPING, UTILITIES, TRAVEL, DINE_OUT_OR_ORDER, FUN_AND_PLAY, FLIGHTS, INSURANCE, ETC
    REFUND,                         // Same as PURCHASE
    CREDIT_CARD_BILL_PAYMENT,       // N/A
    INTEREST,                       // Category: INCOME
    LEND,                           // N/A
    LEND_REPAYMENT,                 // N/A
    BORROW,                         // N/A
    BORROW_REPAYMENT,               // N/A
    SELF_ACCOUNT_TRANSFER,          // N/A
    INVESTMENT,                     // N/A
    SALARY,                         // Category: INCOME
    SWEEP_IN,                       // Fixed Deposit (FD) to account transfer on sweep in enable when account is short of balance
    INTEREST_REV_ON_SWEEP_IN;       // Debit of previously paid interest since FD balance was used to cover account balance

    private static final java.util.List<TxnType> CREDIT_TYPES = java.util.List.of(
            REFUND,
            SALARY,
            INTEREST,
            BORROW,
            LEND_REPAYMENT,
            SELF_ACCOUNT_TRANSFER,
            SWEEP_IN
    );

    private static final java.util.List<TxnType> DEBIT_TYPES = java.util.List.of(
            PURCHASE,
            CREDIT_CARD_BILL_PAYMENT,
            LEND,
            BORROW_REPAYMENT,
            SELF_ACCOUNT_TRANSFER,
            INVESTMENT,
            INTEREST_REV_ON_SWEEP_IN
    );

    /**
     * Returns the permitted {@link TxnType} options for the given transaction direction.
     * Falls back to all types if direction is {@code null}.
     */
    public static java.util.List<TxnType> forDirection(TxnDirection direction) {
        if (direction == null) {
            return java.util.List.of(values());
        }
        return switch (direction) {
            case CREDIT -> CREDIT_TYPES;
            case DEBIT -> DEBIT_TYPES;
        };
    }

    /**
     * Returns whether transactions of this type require a budget {@link io.github.harshjoeyit.core.model.TxnCategory}.
     */
    public boolean requiresCategory() {
        return this == PURCHASE || this == REFUND;
    }
}
