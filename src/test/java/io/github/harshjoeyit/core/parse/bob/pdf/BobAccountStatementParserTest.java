package io.github.harshjoeyit.core.parse.bob.pdf;

import io.github.harshjoeyit.core.model.NormalizedTransaction;
import io.github.harshjoeyit.core.model.TxnReviewStatus;
import io.github.harshjoeyit.core.parse.NarrationTooling;
import io.github.harshjoeyit.core.parse.bob.narration.BobAchNarrationParser;
import io.github.harshjoeyit.core.parse.bob.narration.BobUpiNarrationParser;
import io.github.harshjoeyit.core.parse.exception.MalformedPdfException;
import io.github.harshjoeyit.core.parse.exception.PdfPasswordException;
import io.github.harshjoeyit.core.parse.model.TxnDirection;
import io.github.harshjoeyit.core.parse.model.TxnMode;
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
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BobAccountStatementParserTest {

    @TempDir
    Path tempDir;

    private BobAccountStatementParser parser;

    @BeforeEach
    void setUp() {
        parser = new BobAccountStatementParser(Set.of(
                new BobUpiNarrationParser(new NarrationTooling()),
                new BobAchNarrationParser()
        ));
    }

    @Test
    void parsePdf_parsesWithdrawalsDepositsWrappedNarrationsAndIgnoresBalancesAndFooters() throws Exception {
        File pdf = createSyntheticBobPdf("bob-july.pdf", null);

        List<NormalizedTransaction> txns = parser.parsePdf(pdf, null);

        assertThat(txns).hasSize(5);

        // 1. Wrapped UPI withdrawal with comment
        NormalizedTransaction amazon = txns.get(0);
        assertThat(amazon.getDatetime()).isEqualTo(LocalDateTime.of(2025, 7, 6, 22, 8, 10));
        assertThat(amazon.getAmount()).isEqualTo(85.00);
        assertThat(amazon.getDirection()).isEqualTo(TxnDirection.DEBIT);
        assertThat(amazon.getMode()).isEqualTo(TxnMode.UPI);
        assertThat(amazon.getType()).isNull();
        assertThat(amazon.getCategory()).isNull();
        assertThat(amazon.getCounterparty()).isEqualTo("amazon@rapl");
        assertThat(amazon.getCounterpartyId()).isEqualTo("amazon@rapl");
        assertThat(amazon.getUserComment()).isEqualTo("Sample note");
        assertThat(amazon.getBankReference()).isEqualTo("100000000001");
        assertThat(amazon.getReviewStatus()).isEqualTo(TxnReviewStatus.PENDING);

        // 2. Mid-token wrapped UPI withdrawal
        NormalizedTransaction friendTxn = txns.get(1);
        assertThat(friendTxn.getDatetime()).isEqualTo(LocalDateTime.of(2025, 7, 9, 13, 12, 58));
        assertThat(friendTxn.getAmount()).isEqualTo(856.00);
        assertThat(friendTxn.getDirection()).isEqualTo(TxnDirection.DEBIT);
        assertThat(friendTxn.getCounterparty()).isEqualTo("alice.doe123@ybl");
        assertThat(friendTxn.getCounterpartyId()).isEqualTo("alice.doe123@ybl");
        assertThat(friendTxn.getUserComment()).isNull();

        // 3. Wrapped UPI deposit
        NormalizedTransaction deposit = txns.get(2);
        assertThat(deposit.getDatetime()).isEqualTo(LocalDateTime.of(2025, 7, 10, 9, 58, 21));
        assertThat(deposit.getAmount()).isEqualTo(72000.00);
        assertThat(deposit.getDirection()).isEqualTo(TxnDirection.CREDIT);
        assertThat(deposit.getCounterparty()).isEqualTo("9000000002@yescred");
        assertThat(deposit.getCounterpartyId()).isEqualTo("9000000002@yescred");

        // 4. Wrapped ACHCR deposit (no time in narration -> start of day)
        NormalizedTransaction ach = txns.get(3);
        assertThat(ach.getDatetime()).isEqualTo(LocalDateTime.of(2025, 7, 18, 0, 0));
        assertThat(ach.getAmount()).isEqualTo(10.50);
        assertThat(ach.getDirection()).isEqualTo(TxnDirection.CREDIT);
        assertThat(ach.getMode()).isEqualTo(TxnMode.TP);
        assertThat(ach.getCounterparty()).isEqualTo("ACMEINSURANCE");
        assertThat(ach.getBankReference()).isEqualTo("999000111222");

        // 5. Truncated UPI ID falling back cleanly without breaking or turning into userComment
        NormalizedTransaction truncated = txns.get(4);
        assertThat(truncated.getDatetime()).isEqualTo(LocalDateTime.of(2025, 7, 21, 0, 0));
        assertThat(truncated.getAmount()).isEqualTo(30.00);
        assertThat(truncated.getDirection()).isEqualTo(TxnDirection.DEBIT);
        assertThat(truncated.getMode()).isEqualTo(TxnMode.UPI);
        assertThat(truncated.getType()).isNull();
        assertThat(truncated.getCategory()).isNull();
        assertThat(truncated.getCounterparty()).isEqualTo("UPI/100000000004/18:59:56/UPI/sample.user-1@o");
        assertThat(truncated.getCounterpartyId()).isNull();
        assertThat(truncated.getUserComment()).isNull();
        assertThat(truncated.getReviewStatus()).isEqualTo(TxnReviewStatus.PENDING);
    }

    @Test
    void parsePdf_throwsPdfPasswordException_whenLockedAndPasswordMissingOrWrong() throws Exception {
        File pdf = createSyntheticBobPdf("bob-locked.pdf", "bob123");

        assertThatThrownBy(() -> parser.parsePdf(pdf, null))
                .isInstanceOf(PdfPasswordException.class);

        List<NormalizedTransaction> unlocked = parser.parsePdf(pdf, "bob123");
        assertThat(unlocked).hasSize(5);
    }

    @Test
    void parsePdf_throwsMalformedPdfException_whenTableHeaderMissing() throws Exception {
        File pdf = tempDir.resolve("bad-bob.pdf").toFile();
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            try (PDPageContentStream stream = new PDPageContentStream(doc, page)) {
                writeAt(stream, font, 40, 700, "Unrelated PDF content");
            }
            doc.save(pdf);
        }

        assertThatThrownBy(() -> parser.parsePdf(pdf, null))
                .isInstanceOf(MalformedPdfException.class)
                .hasMessageContaining("table header not found");
    }

    @Test
    void parsePdf_supportsTopAlignedDateRowsToo() throws Exception {
        File pdf = tempDir.resolve("bob-top-aligned.pdf").toFile();
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            try (PDPageContentStream stream = new PDPageContentStream(doc, page)) {
                writeAt(stream, font, 40, 700, "DATE");
                writeAt(stream, font, 105, 700, "NARRATION");
                writeAt(stream, font, 330, 700, "WITHDRAWAL (DR)");
                writeAt(stream, font, 435, 700, "DEPOSIT (CR)");
                writeAt(stream, font, 520, 700, "BALANCE");

                writeAt(stream, font, 40, 678, "06-07-2025");
                writeAt(stream, font, 105, 678, "UPI/100000000001/22:08:10/UPI/amazon@rapl/");
                writeAt(stream, font, 105, 667, "Sample note");
                writeAt(stream, font, 385, 667, "85.00");
                writeAt(stream, font, 520, 667, "3546.40 Cr");

                writeAt(stream, font, 40, 645, "09-07-2025");
                writeAt(stream, font, 105, 645, "UPI/100000000005/13:12:58/UPI/alice.doe");
                writeAt(stream, font, 105, 634, "123@ybl");
                writeAt(stream, font, 380, 634, "856.00");
                writeAt(stream, font, 520, 634, "2690.40 Cr");
            }
            doc.save(pdf);
        }

        List<NormalizedTransaction> txns = parser.parsePdf(pdf, null);

        assertThat(txns).hasSize(2);
        assertThat(txns.get(0).getCounterparty()).isEqualTo("amazon@rapl");
        assertThat(txns.get(0).getUserComment()).isEqualTo("Sample note");
        assertThat(txns.get(1).getCounterparty()).isEqualTo("alice.doe123@ybl");
    }

    @Test
    void parsePdf_supportsVerticallyCenteredDateRowsAsInBobStatements() throws Exception {
        File pdf = tempDir.resolve("bob-centered.pdf").toFile();
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            try (PDPageContentStream stream = new PDPageContentStream(doc, page)) {
                writeAt(stream, font, 40, 710, "DATE");
                writeAt(stream, font, 105, 710, "NARRATION");
                writeAt(stream, font, 330, 710, "WITHDRAWAL (DR)");
                writeAt(stream, font, 435, 710, "DEPOSIT (CR)");
                writeAt(stream, font, 520, 710, "BALANCE");

                writeAt(stream, font, 40, 690, "01-07-2025");
                writeAt(stream, font, 105, 690, "Opening Balance");
                writeAt(stream, font, 520, 690, "3631.40 Cr");

                // Row 1: DATE/amount/balance vertically centered between narration Line 1 and Line 2
                writeAt(stream, font, 105, 672, "UPI/100000000001/22:08:10/UPI/amazon@rapl/");
                writeAt(stream, font, 40, 667, "06-07-2025");
                writeAt(stream, font, 385, 667, "85.00");
                writeAt(stream, font, 520, 667, "3546.40 Cr");
                writeAt(stream, font, 105, 662, "Sample note");

                // Row 2: DATE/amount/balance vertically centered between narration Line 1 and Line 2
                writeAt(stream, font, 105, 642, "UPI/100000000005/13:12:58/UPI/alice.doe");
                writeAt(stream, font, 40, 637, "09-07-2025");
                writeAt(stream, font, 380, 637, "856.00");
                writeAt(stream, font, 520, 637, "2690.40 Cr");
                writeAt(stream, font, 105, 632, "123@ybl");

                writeAt(stream, font, 40, 610, "31-07-2025");
                writeAt(stream, font, 105, 610, "Closing Balance");
                writeAt(stream, font, 520, 610, "2690.40 Cr");
            }
            doc.save(pdf);
        }

        List<NormalizedTransaction> txns = parser.parsePdf(pdf, null);

        assertThat(txns).hasSize(2);
        assertThat(txns.get(0).getDatetime()).isEqualTo(LocalDateTime.of(2025, 7, 6, 22, 8, 10));
        assertThat(txns.get(0).getCounterparty()).isEqualTo("amazon@rapl");
        assertThat(txns.get(0).getUserComment()).isEqualTo("Sample note");
        assertThat(txns.get(0).getAmount()).isEqualTo(85.00);
        assertThat(txns.get(0).getDirection()).isEqualTo(TxnDirection.DEBIT);

        assertThat(txns.get(1).getDatetime()).isEqualTo(LocalDateTime.of(2025, 7, 9, 13, 12, 58));
        assertThat(txns.get(1).getCounterparty()).isEqualTo("alice.doe123@ybl");
        assertThat(txns.get(1).getUserComment()).isNull();
        assertThat(txns.get(1).getAmount()).isEqualTo(856.00);
        assertThat(txns.get(1).getDirection()).isEqualTo(TxnDirection.DEBIT);
    }

    /**
     * Regression test for quarterly interest rows (e.g. "77660100002487:Int.Pd:01-08-2026 to\n31-10-2026"):
     * even when a wrapped narration line starts with dd-MM-yyyy and the NARRATION header is centered,
     * "31-10-2026" must stay in NARRATION instead of starting a new transaction row.
     */
    @Test
    void parsePdf_ignoresDateLikeTextInsideNarrationColumn() throws Exception {
        File pdf = tempDir.resolve("bob-date-in-narration.pdf").toFile();
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            try (PDPageContentStream stream = new PDPageContentStream(doc, page)) {
                writeAt(stream, font, 45, 710, "DATE");
                // Center NARRATION header as in real BoB PDFs while keeping row text left-aligned at x=95
                writeAt(stream, font, 185, 710, "NARRATION");
                writeAt(stream, font, 330, 710, "WITHDRAWAL (DR)");
                writeAt(stream, font, 435, 710, "DEPOSIT (CR)");
                writeAt(stream, font, 520, 710, "BALANCE");

                writeAt(stream, font, 40, 690, "01-11-2026");
                writeAt(stream, font, 95, 690, "Opening Balance");
                writeAt(stream, font, 520, 690, "6637.34 Cr");

                // Wrapped narration whose second line starts with a dd-MM-yyyy date in the NARRATION column
                writeAt(stream, font, 95, 672, "77660100002487:Int.Pd:01-08-2026 to");
                writeAt(stream, font, 40, 667, "04-11-2026");
                writeAt(stream, font, 470, 667, "95.00");
                writeAt(stream, font, 520, 667, "6732.34 Cr");
                writeAt(stream, font, 95, 662, "31-10-2026");

                writeAt(stream, font, 40, 640, "30-11-2026");
                writeAt(stream, font, 95, 640, "Closing Balance");
                writeAt(stream, font, 520, 640, "6732.34 Cr");
            }
            doc.save(pdf);
        }

        List<NormalizedTransaction> txns = parser.parsePdf(pdf, null);

        assertThat(txns).hasSize(1);
        assertThat(txns.get(0).getDatetime()).isEqualTo(LocalDateTime.of(2026, 11, 4, 0, 0));
        assertThat(txns.get(0).getAmount()).isEqualTo(95.00);
        assertThat(txns.get(0).getDirection()).isEqualTo(TxnDirection.CREDIT);
        assertThat(txns.get(0).getCounterparty()).isEqualTo("77660100002487:Int.Pd:01-08-2026 to 31-10-2026");
    }

    private File createSyntheticBobPdf(String filename, String password) throws IOException {
        File file = tempDir.resolve(filename).toFile();
        try (PDDocument doc = new PDDocument()) {
            PDPage page1 = new PDPage();
            doc.addPage(page1);
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);

            try (PDPageContentStream stream = new PDPageContentStream(doc, page1)) {
                // Account metadata header
                writeAt(stream, font, 40, 740, "Statement of transactions in Savings Account 00000100001234");

                // Table header
                writeAt(stream, font, 40, 700, "DATE");
                writeAt(stream, font, 105, 700, "NARRATION");
                writeAt(stream, font, 285, 700, "CHQ.NO.");
                writeAt(stream, font, 330, 700, "WITHDRAWAL (DR)");
                writeAt(stream, font, 435, 700, "DEPOSIT (CR)");
                writeAt(stream, font, 520, 700, "BALANCE");

                // Opening Balance
                writeAt(stream, font, 40, 680, "01-07-2025");
                writeAt(stream, font, 105, 680, "Opening Balance");
                writeAt(stream, font, 520, 680, "3631.40 Cr");

                // Row 1: Bottom-aligned DATE/amount/balance (matches real BoB PDF layout)
                writeAt(stream, font, 105, 658, "UPI/100000000001/22:08:10/UPI/amazon@rapl/");
                writeAt(stream, font, 40, 647, "06-07-2025");
                writeAt(stream, font, 105, 647, "Sample note");
                writeAt(stream, font, 385, 647, "85.00");
                writeAt(stream, font, 520, 647, "3546.40 Cr");

                // Row 2: Mid-token wrap with bottom-aligned DATE
                writeAt(stream, font, 105, 625, "UPI/100000000005/13:12:58/UPI/alice.doe");
                writeAt(stream, font, 40, 614, "09-07-2025");
                writeAt(stream, font, 105, 614, "123@ybl");
                writeAt(stream, font, 380, 614, "856.00");
                writeAt(stream, font, 520, 614, "2690.40 Cr");

                // Row 3: UPI credit with @ wrap and bottom-aligned DATE
                writeAt(stream, font, 105, 592, "UPI/100000000003/09:58:21/UPI/9000000002@");
                writeAt(stream, font, 40, 581, "10-07-2025");
                writeAt(stream, font, 105, 581, "yescred/");
                writeAt(stream, font, 460, 581, "72000.00");
                writeAt(stream, font, 515, 581, "74690.40 Cr");

                // Row 4: ACHCR credit with ref wrap and bottom-aligned DATE
                writeAt(stream, font, 105, 559, "ACHCR/ACMEINSURANCE/1234567890/999");
                writeAt(stream, font, 40, 548, "18-07-2025");
                writeAt(stream, font, 105, 548, "000111222");
                writeAt(stream, font, 470, 548, "10.50");
                writeAt(stream, font, 515, 548, "74700.90 Cr");

                // Row 5: Severely truncated UPI ID falling back safely
                writeAt(stream, font, 105, 526, "UPI/100000000004/18:59:56/UPI/sample.user-");
                writeAt(stream, font, 40, 515, "21-07-2025");
                writeAt(stream, font, 105, 515, "1@o");
                writeAt(stream, font, 385, 515, "30.00");
                writeAt(stream, font, 515, 515, "74670.90 Cr");

                // Closing Balance & Footer
                writeAt(stream, font, 40, 493, "31-07-2025");
                writeAt(stream, font, 105, 493, "Closing Balance");
                writeAt(stream, font, 515, 493, "74670.90 Cr");
                writeAt(stream, font, 490, 460, "Page 1 | 2");
            }

            PDPage page2 = new PDPage();
            doc.addPage(page2);
            try (PDPageContentStream stream2 = new PDPageContentStream(doc, page2)) {
                writeAt(stream2, font, 40, 720, "ABBREVIATIONS");
                writeAt(stream2, font, 40, 700, "INT - Interest");
                writeAt(stream2, font, 40, 680, "IMPORTANT MESSAGES FOR YOU");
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
        stream.setFont(font, 9);
        stream.newLineAtOffset(x, y);
        stream.showText(text);
        stream.endText();
    }
}
