package io.github.harshjoeyit.core.parse.hdfc.pdf;

import io.github.harshjoeyit.core.model.NormalizedTransaction;
import io.github.harshjoeyit.core.model.TxnReviewStatus;
import io.github.harshjoeyit.core.parse.exception.MalformedPdfException;
import io.github.harshjoeyit.core.parse.exception.PdfPasswordException;
import io.github.harshjoeyit.core.model.CounterpartyType;
import io.github.harshjoeyit.core.model.TxnDirection;
import io.github.harshjoeyit.core.model.TxnMode;
import io.github.harshjoeyit.core.model.TxnType;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HdfcCreditCardPdfStatementParserTest {

    @TempDir
    Path tempDir;

    private HdfcCreditCardPdfStatementParser parser;

    @BeforeEach
    void setUp() {
        parser = new HdfcCreditCardPdfStatementParser();
    }

    @Test
    void parsePdf_parsesDebitsCreditsEmiAndBillPayments_whileIgnoringSidebarAndSummary() throws Exception {
        File pdf = createSyntheticHdfcCcPdf("hdfc-cc.pdf", null);

        List<NormalizedTransaction> txns = parser.parsePdf(pdf, null);

        assertThat(txns).hasSize(4);

        // 1. Regular debit (Page 1, alongside left-sidebar promo text that must be ignored)
        NormalizedTransaction debit = txns.get(0);
        assertThat(debit.getDatetime()).isEqualTo(LocalDateTime.of(2026, 10, 16, 21, 27));
        assertThat(debit.getAmount()).isEqualTo(954.00);
        assertThat(debit.getDirection()).isEqualTo(TxnDirection.DEBIT);
        assertThat(debit.getType()).isEqualTo(TxnType.PURCHASE);
        assertThat(debit.getMode()).isEqualTo(TxnMode.CREDIT_CARD);
        assertThat(debit.getCounterparty()).isEqualTo("ASSPLBangalore");
        assertThat(debit.getCounterpartyType()).isEqualTo(CounterpartyType.MERCHANT);
        assertThat(debit.getBankReference()).isNull();
        assertThat(debit.getReviewStatus()).isEqualTo(TxnReviewStatus.PENDING);

        // 2. Credit refund (+ Rs)
        NormalizedTransaction refund = txns.get(1);
        assertThat(refund.getDatetime()).isEqualTo(LocalDateTime.of(2026, 10, 19, 0, 0));
        assertThat(refund.getAmount()).isEqualTo(949.00);
        assertThat(refund.getDirection()).isEqualTo(TxnDirection.CREDIT);
        assertThat(refund.getType()).isEqualTo(TxnType.REFUND);
        assertThat(refund.getCounterparty()).isEqualTo("ASSPLBangalore");
        assertThat(refund.getCounterpartyType()).isEqualTo(CounterpartyType.MERCHANT);
        assertThat(refund.getBankReference()).isNull();

        // 3. Credit card bill payment (Page 2, bankReference stays null like CSV)
        NormalizedTransaction billPayment = txns.get(2);
        assertThat(billPayment.getDatetime()).isEqualTo(LocalDateTime.of(2026, 10, 30, 13, 1));
        assertThat(billPayment.getAmount()).isEqualTo(12136.00);
        assertThat(billPayment.getDirection()).isEqualTo(TxnDirection.CREDIT);
        assertThat(billPayment.getType()).isEqualTo(TxnType.CREDIT_CARD_BILL_PAYMENT);
        assertThat(billPayment.getCounterpartyType()).isEqualTo(CounterpartyType.BANK);
        assertThat(billPayment.getBankReference()).isNull();

        // 4. EMI badge stripped cleanly
        NormalizedTransaction emi = txns.get(3);
        assertThat(emi.getDatetime()).isEqualTo(LocalDateTime.of(2026, 10, 31, 15, 11));
        assertThat(emi.getAmount()).isEqualTo(14483.00);
        assertThat(emi.getDirection()).isEqualTo(TxnDirection.DEBIT);
        assertThat(emi.getType()).isEqualTo(TxnType.PURCHASE);
        assertThat(emi.getCounterparty()).isEqualTo("AMAZON PAY INDIA PRIVABangalore");
    }

    @Test
    void parsePdf_propagatesPdfPasswordException_whenLocked() throws Exception {
        File pdf = createSyntheticHdfcCcPdf("hdfc-locked.pdf", "hdfc123");

        assertThatThrownBy(() -> parser.parsePdf(pdf, null))
                .isInstanceOf(PdfPasswordException.class);

        assertThat(parser.parsePdf(pdf, "hdfc123")).hasSize(4);
    }

    @Test
    void parsePdf_throwsMalformedPdfException_whenTableHeaderMissing() throws Exception {
        File pdf = tempDir.resolve("bad-hdfc.pdf").toFile();
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            try (PDPageContentStream stream = new PDPageContentStream(doc, page)) {
                writeAt(stream, font, 40, 700, "Unrelated statement content");
            }
            doc.save(pdf);
        }

        assertThatThrownBy(() -> parser.parsePdf(pdf, null))
                .isInstanceOf(MalformedPdfException.class)
                .hasMessageContaining("table header not found");
    }

    private File createSyntheticHdfcCcPdf(String filename, String password) throws IOException {
        File file = tempDir.resolve(filename).toFile();
        try (PDDocument doc = new PDDocument()) {
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);

            // Page 1: Left sidebar promo + Domestic Transactions table
            PDPage page1 = new PDPage();
            doc.addPage(page1);
            try (PDPageContentStream stream = new PDPageContentStream(doc, page1)) {
                writeAt(stream, font, 30, 320, "Benefits on your card");
                writeAt(stream, font, 30, 290, "Wellness that pays you back!");

                writeAt(stream, font, 175, 340, "Domestic Transactions");
                writeAt(stream, font, 175, 320, "DATE & TIME");
                writeAt(stream, font, 270, 320, "TRANSACTION DESCRIPTION");
                writeAt(stream, font, 515, 320, "AMOUNT");
                writeAt(stream, font, 565, 320, "PI");

                writeAt(stream, font, 270, 305, "SAMPLE CARDHOLDER [CKYC ID : 50000000000001 ]");

                writeAt(stream, font, 175, 290, "16/10/2026| 21:27");
                writeAt(stream, font, 270, 290, "ASSPLBangalore");
                writeAt(stream, font, 520, 290, "C 954.00");
                writeAt(stream, font, 570, 290, "l");

                writeAt(stream, font, 175, 275, "19/10/2026| 00:00");
                writeAt(stream, font, 270, 275, "ASSPLBangalore");
                writeAt(stream, font, 515, 275, "+ C 949.00");
                writeAt(stream, font, 570, 275, "l");

                writeAt(stream, font, 30, 40, "Page 1 of 3");
            }

            // Page 2: Continuation table + EMI badge + Eligible for EMI summary
            PDPage page2 = new PDPage();
            doc.addPage(page2);
            try (PDPageContentStream stream = new PDPageContentStream(doc, page2)) {
                writeAt(stream, font, 175, 700, "Domestic Transactions");
                writeAt(stream, font, 175, 680, "DATE & TIME");
                writeAt(stream, font, 270, 680, "TRANSACTION DESCRIPTION");
                writeAt(stream, font, 515, 680, "AMOUNT");
                writeAt(stream, font, 565, 680, "PI");

                writeAt(stream, font, 175, 665, "30/10/2026| 13:01");
                writeAt(stream, font, 270, 665, "CREDIT CARD PAYMENTNet Banking (Ref# 00000000001030020666331)");
                writeAt(stream, font, 520, 665, "+ C 12,136.00");

                writeAt(stream, font, 175, 650, "31/10/2026| 15:11");
                writeAt(stream, font, 248, 650, "EMI");
                writeAt(stream, font, 270, 650, "AMAZON PAY INDIA PRIVABangalore");
                writeAt(stream, font, 525, 650, "C 14,483.00");

                writeAt(stream, font, 320, 626, "TRANSACTIONS");
                writeAt(stream, font, 430, 626, "TOTAL AMOUNT");
                writeAt(stream, font, 175, 620, "Eligible for EMI");
                writeAt(stream, font, 175, 600, "Rewards Program Points Summary");
                writeAt(stream, font, 30, 40, "Page 2 of 3");
            }

            // Page 3: GST table (must be ignored)
            PDPage page3 = new PDPage();
            doc.addPage(page3);
            try (PDPageContentStream stream = new PDPageContentStream(doc, page3)) {
                writeAt(stream, font, 40, 700, "Important Information");
                writeAt(stream, font, 180, 650, "SGST-VPS *********** - Rate 9.0 - 33****");
            }

            if (password != null) {
                AccessPermission ap = new AccessPermission();
                StandardProtectionPolicy policy = new StandardProtectionPolicy("owner-" + password, password, ap);
                policy.setEncryptionKeyLength(128);
                doc.protect(policy);
            }
            doc.save(file);
        }
        return file;
    }

    private void writeAt(PDPageContentStream stream, PDType1Font font, float x, float y, String text) throws IOException {
        stream.beginText();
        stream.setFont(font, 7);
        stream.newLineAtOffset(x, y);
        stream.showText(text);
        stream.endText();
    }
}
