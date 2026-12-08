package io.github.harshjoeyit.core.parse.icici.pdf;

import io.github.harshjoeyit.core.model.NormalizedTransaction;
import io.github.harshjoeyit.core.model.TxnReviewStatus;
import io.github.harshjoeyit.core.parse.model.CounterpartyType;
import io.github.harshjoeyit.core.parse.model.TxnDirection;
import io.github.harshjoeyit.core.parse.model.TxnMode;
import io.github.harshjoeyit.core.parse.model.TxnType;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class IciciCreditCardAnnualStatementParserTest {

    @TempDir
    Path tempDir;

    private IciciCreditCardAnnualStatementParser parser;

    @BeforeEach
    void setUp() {
        parser = new IciciCreditCardAnnualStatementParser();
    }

    @Test
    void parseText_parsesDebitsWrappedDescriptionsPaymentsAndRefunds() {
        String text = """
                CREDIT CARD E-STATEMENT
                Statement Period
                01/04/2024 TO 31/03/2025
                TRANSACTION DETAILS
                Card Number : 4315 XXXX XXXX 0000
                Date Ref. Number Transaction Details Currency International
                amount Amount(in )
                01-APR-24 74332744093409254927211 AIX CONNECT PRIVATE LI BANGALORE IN 0.00 300.00
                04-APR-24 74332744096409575144790 EASE MY TRIP NEW DELHI IN 0.00 8,092.00
                11-APR-24 74766514102414223992735 RAZ*RELIANCE RETAIL LI HTTPS://WWW.J
                IN
                0.00 1,768.82
                15-APR-24 410689517710 UPI Payment Received 0.00 -33,448.0
                10-JUN-24 74766514162423491721848 SWIGGY WWW.SWIGGY.IN IN 0.00 -256.0
                12-JUN-24 74766514162423491729999 OPENAI CHATGPT USD 20.00 1,680.50
                The category of service:Credit & Debit Card,Charge Card or Other payment Card service.
                REGISTERED OFFICE IS ICICI BANK LIMITED
                """;

        List<NormalizedTransaction> result = parser.parseText(text);

        assertThat(result).hasSize(6);

        NormalizedTransaction debit = result.get(0);
        assertThat(debit.getDatetime()).isEqualTo(LocalDateTime.of(2024, 4, 1, 0, 0));
        assertThat(debit.getAmount()).isEqualTo(300.00);
        assertThat(debit.getDirection()).isEqualTo(TxnDirection.DEBIT);
        assertThat(debit.getType()).isEqualTo(TxnType.PURCHASE);
        assertThat(debit.getMode()).isEqualTo(TxnMode.CREDIT_CARD);
        assertThat(debit.getCounterparty()).isEqualTo("AIX CONNECT PRIVATE LI BANGALORE IN");
        assertThat(debit.getCounterpartyType()).isEqualTo(CounterpartyType.MERCHANT);
        assertThat(debit.getBankReference()).isEqualTo("74332744093409254927211");
        assertThat(debit.getReviewStatus()).isEqualTo(TxnReviewStatus.PENDING);

        NormalizedTransaction commaAmount = result.get(1);
        assertThat(commaAmount.getAmount()).isEqualTo(8092.00);

        NormalizedTransaction wrapped = result.get(2);
        assertThat(wrapped.getCounterparty()).isEqualTo("RAZ*RELIANCE RETAIL LI HTTPS://WWW.J IN");
        assertThat(wrapped.getAmount()).isEqualTo(1768.82);

        NormalizedTransaction billPayment = result.get(3);
        assertThat(billPayment.getAmount()).isEqualTo(33448.0);
        assertThat(billPayment.getDirection()).isEqualTo(TxnDirection.CREDIT);
        assertThat(billPayment.getType()).isEqualTo(TxnType.CREDIT_CARD_BILL_PAYMENT);
        assertThat(billPayment.getCounterpartyType()).isEqualTo(CounterpartyType.BANK);
        assertThat(billPayment.getBankReference()).isEqualTo("410689517710");

        NormalizedTransaction refund = result.get(4);
        assertThat(refund.getDatetime()).isEqualTo(LocalDateTime.of(2024, 6, 10, 0, 0));
        assertThat(refund.getAmount()).isEqualTo(256.0);
        assertThat(refund.getDirection()).isEqualTo(TxnDirection.CREDIT);
        assertThat(refund.getType()).isEqualTo(TxnType.REFUND);
        assertThat(refund.getCounterpartyType()).isEqualTo(CounterpartyType.MERCHANT);

        NormalizedTransaction intl = result.get(5);
        assertThat(intl.getCounterparty()).isEqualTo("OPENAI CHATGPT");
        assertThat(intl.getAmount()).isEqualTo(1680.50);
    }

    @Test
    void parseText_keepsWrappedTextBeforeAmounts_whenAmountsAppearOnFirstLine() {
        String text = """
                05-MAY-24 74766514102414223992735 RAZ*RELIANCE RETAIL LI HTTPS://WWW.J 0.00 1,768.82
                IN
                06-MAY-24 74332744094409381501482 ZOMATO NEW DELHI IN 0.00 272.72
                """;

        List<NormalizedTransaction> result = parser.parseText(text);

        assertThat(result).hasSize(2);
        assertThat(result.get(0).getCounterparty()).isEqualTo("RAZ*RELIANCE RETAIL LI HTTPS://WWW.J IN");
        assertThat(result.get(0).getAmount()).isEqualTo(1768.82);
    }

    @Test
    void parsePdf_readsGeneratedAnnualPdfFile() throws Exception {
        File pdf = createPdf("icici-annual.pdf", List.of(
                "TRANSACTION DETAILS",
                "Date Ref. Number Transaction Details Currency International amount Amount(in Rs)",
                "01-APR-24 74332744093409254927211 ZOMATO NEW DELHI IN 0.00 272.72",
                "15-APR-24 410689517710 UPI Payment Received 0.00 -33,448.0"
        ));

        List<NormalizedTransaction> result = parser.parsePdf(pdf, null);

        assertThat(result).hasSize(2);
        assertThat(result.get(0).getAmount()).isEqualTo(272.72);
        assertThat(result.get(1).getType()).isEqualTo(TxnType.CREDIT_CARD_BILL_PAYMENT);
    }

    @Test
    void parseText_parsesRowsWithoutReferenceNumberAndWithAlphanumericReferenceNumber() {
        String text = """
                01-OCT-24 74208474275500019238236 OTT* SIDE+ BY SIDEMEN WORTHING GB 0.00 737.68
                02-OCT-24 DCC Fee 0.00 7.38
                02-OCT-24 DCC Fee 0.00 2.29
                02-OCT-24 IGST-CI@18% 0.00 0.41
                16-MAY-24 Reversal of Fuel Surcharge 0.00 -10.00
                21-MAR-25 DP115080004412Yo6ByE BBPS Payment received 0.00 -11,192.66
                """;

        List<NormalizedTransaction> result = parser.parseText(text);

        assertThat(result).hasSize(6);

        assertThat(result.get(0).getAmount()).isEqualTo(737.68);
        assertThat(result.get(0).getCounterparty()).isEqualTo("OTT* SIDE+ BY SIDEMEN WORTHING GB");
        assertThat(result.get(0).getBankReference()).isEqualTo("74208474275500019238236");

        assertThat(result.get(1).getAmount()).isEqualTo(7.38);
        assertThat(result.get(1).getCounterparty()).isEqualTo("DCC Fee");
        assertThat(result.get(1).getBankReference()).isNull();
        assertThat(result.get(1).getDirection()).isEqualTo(TxnDirection.DEBIT);

        assertThat(result.get(2).getAmount()).isEqualTo(2.29);
        assertThat(result.get(2).getCounterparty()).isEqualTo("DCC Fee");
        assertThat(result.get(2).getBankReference()).isNull();

        assertThat(result.get(3).getAmount()).isEqualTo(0.41);
        assertThat(result.get(3).getCounterparty()).isEqualTo("IGST-CI@18%");
        assertThat(result.get(3).getBankReference()).isNull();

        assertThat(result.get(4).getAmount()).isEqualTo(10.00);
        assertThat(result.get(4).getCounterparty()).isEqualTo("Reversal of Fuel Surcharge");
        assertThat(result.get(4).getBankReference()).isNull();
        assertThat(result.get(4).getDirection()).isEqualTo(TxnDirection.CREDIT);
        assertThat(result.get(4).getType()).isEqualTo(TxnType.REFUND);

        assertThat(result.get(5).getAmount()).isEqualTo(11192.66);
        assertThat(result.get(5).getCounterparty()).isEqualTo("BBPS Payment received");
        assertThat(result.get(5).getBankReference()).isEqualTo("DP115080004412Yo6ByE");
        assertThat(result.get(5).getDirection()).isEqualTo(TxnDirection.CREDIT);
        assertThat(result.get(5).getType()).isEqualTo(TxnType.CREDIT_CARD_BILL_PAYMENT);
        assertThat(result.get(5).getCounterpartyType()).isEqualTo(CounterpartyType.BANK);
    }

    private File createPdf(String filename, List<String> lines) throws IOException {
        File file = tempDir.resolve(filename).toFile();
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            try (PDPageContentStream stream = new PDPageContentStream(doc, page)) {
                stream.beginText();
                stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 10);
                stream.setLeading(14f);
                stream.newLineAtOffset(40, 720);
                for (String line : lines) {
                    stream.showText(line);
                    stream.newLine();
                }
                stream.endText();
            }
            doc.save(file);
        }
        return file;
    }
}
