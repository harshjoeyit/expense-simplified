package io.github.harshjoeyit.core.parse.icici.pdf;

import io.github.harshjoeyit.core.model.NormalizedTransaction;
import io.github.harshjoeyit.core.model.TxnReviewStatus;
import io.github.harshjoeyit.core.parse.model.CounterpartyType;
import io.github.harshjoeyit.core.parse.model.TxnDirection;
import io.github.harshjoeyit.core.parse.model.TxnMode;
import io.github.harshjoeyit.core.parse.model.TxnType;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

/**
 * Shared transaction-normalization helpers for ICICI credit card PDF parsers.
 */
final class IciciCreditCardParserSupport {

    private static final List<String> BILL_PAYMENT_KEYWORDS = List.of(
            "PAYMENT RECEIVED",
            "CC PAYMENT",
            "CREDIT CARD PAYMENT"
    );

    private IciciCreditCardParserSupport() {
    }

    static NormalizedTransaction buildTransaction(
            LocalDate date,
            double signedOrAbsoluteAmount,
            TxnDirection direction,
            String description,
            String bankReference,
            String rawTxn
    ) {
        String cleanDesc = description.trim().replaceAll("\\s+", " ");
        TxnType type = resolveTxnType(cleanDesc, direction);
        CounterpartyType counterpartyType = type == TxnType.CREDIT_CARD_BILL_PAYMENT
                ? CounterpartyType.BANK
                : CounterpartyType.MERCHANT;

        LocalDateTime dateTime = date.atStartOfDay();
        LocalDateTime now = LocalDateTime.now();

        return NormalizedTransaction.builder()
                .datetime(dateTime)
                .valueDatetime(dateTime)
                .amount(Math.abs(signedOrAbsoluteAmount))
                .direction(direction)
                .type(type)
                .mode(TxnMode.CREDIT_CARD)
                .counterparty(cleanDesc)
                .counterpartyType(counterpartyType)
                .userComment(null)
                .bankReference(bankReference != null && !bankReference.isBlank() ? bankReference.trim() : null)
                .reviewStatus(TxnReviewStatus.PENDING)
                .rawTxn(rawTxn)
                .createdAt(now)
                .updatedAt(now)
                .build();
    }

    private static TxnType resolveTxnType(String description, TxnDirection direction) {
        if (direction == TxnDirection.CREDIT && isCreditCardBillPayment(description)) {
            return TxnType.CREDIT_CARD_BILL_PAYMENT;
        }
        return direction == TxnDirection.CREDIT ? TxnType.REFUND : TxnType.PURCHASE;
    }

    private static boolean isCreditCardBillPayment(String description) {
        String upper = description.toUpperCase(Locale.ROOT);
        for (String keyword : BILL_PAYMENT_KEYWORDS) {
            if (upper.contains(keyword)) {
                return true;
            }
        }
        return false;
    }
}
