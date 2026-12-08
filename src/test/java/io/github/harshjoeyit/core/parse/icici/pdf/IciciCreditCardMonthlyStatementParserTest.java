package io.github.harshjoeyit.core.parse.icici.pdf;

import io.github.harshjoeyit.core.model.NormalizedTransaction;
import io.github.harshjoeyit.core.parse.model.CounterpartyType;
import io.github.harshjoeyit.core.parse.model.TxnDirection;
import io.github.harshjoeyit.core.parse.model.TxnMode;
import io.github.harshjoeyit.core.parse.model.TxnType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class IciciCreditCardMonthlyStatementParserTest {

    private IciciCreditCardMonthlyStatementParser parser;

    @BeforeEach
    void setUp() {
        parser = new IciciCreditCardMonthlyStatementParser();
    }

    @Test
    void parseText_parsesSingleDualDateCrDrAndSerialNumberRows() {
        String text = """
                ICICI Bank Credit Card Statement
                Spends Overview
                01/04/2024 Total Amount Due 12,345.00
                02/04/2024 03/04/2024 AMAZON PAY INDIA BANGALORE 1,250.50 Dr
                05/04/2024 747665141024 SWIGGY INSTAMART 450.00
                10/04/2024 UPI PAYMENT RECEIVED 5,000.00 Cr
                12/04/2024 FLIPKART REFUND 299.00 CR
                """;

        List<NormalizedTransaction> result = parser.parseText(text);

        assertThat(result).hasSize(4);

        NormalizedTransaction dualDate = result.get(0);
        assertThat(dualDate.getDatetime()).isEqualTo(LocalDateTime.of(2024, 4, 2, 0, 0));
        assertThat(dualDate.getValueDatetime()).isEqualTo(LocalDateTime.of(2024, 4, 3, 0, 0));
        assertThat(dualDate.getAmount()).isEqualTo(1250.50);
        assertThat(dualDate.getDirection()).isEqualTo(TxnDirection.DEBIT);
        assertThat(dualDate.getType()).isEqualTo(TxnType.PURCHASE);
        assertThat(dualDate.getMode()).isEqualTo(TxnMode.CREDIT_CARD);
        assertThat(dualDate.getCounterparty()).isEqualTo("AMAZON PAY INDIA BANGALORE");

        NormalizedTransaction withSerNo = result.get(1);
        assertThat(withSerNo.getBankReference()).isEqualTo("747665141024");
        assertThat(withSerNo.getCounterparty()).isEqualTo("SWIGGY INSTAMART");
        assertThat(withSerNo.getAmount()).isEqualTo(450.00);
        assertThat(withSerNo.getDirection()).isEqualTo(TxnDirection.DEBIT);

        NormalizedTransaction billPayment = result.get(2);
        assertThat(billPayment.getAmount()).isEqualTo(5000.00);
        assertThat(billPayment.getDirection()).isEqualTo(TxnDirection.CREDIT);
        assertThat(billPayment.getType()).isEqualTo(TxnType.CREDIT_CARD_BILL_PAYMENT);
        assertThat(billPayment.getCounterpartyType()).isEqualTo(CounterpartyType.BANK);

        NormalizedTransaction refund = result.get(3);
        assertThat(refund.getAmount()).isEqualTo(299.00);
        assertThat(refund.getDirection()).isEqualTo(TxnDirection.CREDIT);
        assertThat(refund.getType()).isEqualTo(TxnType.REFUND);
        assertThat(refund.getCounterpartyType()).isEqualTo(CounterpartyType.MERCHANT);
    }
}
