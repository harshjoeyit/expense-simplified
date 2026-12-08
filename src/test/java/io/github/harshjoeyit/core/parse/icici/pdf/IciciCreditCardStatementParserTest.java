package io.github.harshjoeyit.core.parse.icici.pdf;

import io.github.harshjoeyit.core.model.NormalizedTransaction;
import io.github.harshjoeyit.core.parse.exception.MalformedPdfException;
import io.github.harshjoeyit.core.parse.exception.PdfPasswordException;
import io.github.harshjoeyit.core.parse.model.TxnDirection;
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
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IciciCreditCardStatementParserTest {

    @TempDir
    Path tempDir;

    private IciciCreditCardStatementParser parser;

    @BeforeEach
    void setUp() {
        parser = new IciciCreditCardStatementParser(
                new IciciCreditCardAnnualStatementParser(),
                new IciciCreditCardMonthlyStatementParser()
        );
    }

    @Test
    void parsePdf_parsesAnnualFormatPdf() throws Exception {
        File pdf = createPdf("annual.pdf", List.of(
                "TRANSACTION DETAILS",
                "01-APR-24 74332744093409254927211 ZOMATO NEW DELHI IN 0.00 272.72"
        ), null);

        List<NormalizedTransaction> result = parser.parsePdf(pdf, null);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getAmount()).isEqualTo(272.72);
        assertThat(result.get(0).getDirection()).isEqualTo(TxnDirection.DEBIT);
    }

    @Test
    void parsePdf_fallsBackToMonthlyFormatPdf() throws Exception {
        File pdf = createPdf("monthly.pdf", List.of(
                "Spends Overview",
                "02/04/2024 AMAZON PAY INDIA 1,250.50 Dr",
                "10/04/2024 UPI PAYMENT RECEIVED 5,000.00 Cr"
        ), null);

        List<NormalizedTransaction> result = parser.parsePdf(pdf, null);

        assertThat(result).hasSize(2);
        assertThat(result.get(0).getAmount()).isEqualTo(1250.50);
        assertThat(result.get(1).getDirection()).isEqualTo(TxnDirection.CREDIT);
    }

    @Test
    void parsePdf_propagatesPdfPasswordException_whenEncryptedAndPasswordMissing() throws Exception {
        File pdf = createPdf("locked.pdf", List.of(
                "01-APR-24 74332744093409254927211 ZOMATO NEW DELHI IN 0.00 272.72"
        ), "pass123");

        assertThatThrownBy(() -> parser.parsePdf(pdf, null))
                .isInstanceOf(PdfPasswordException.class);
    }

    @Test
    void parsePdf_throwsMalformedPdfException_whenNeitherParserMatches() throws Exception {
        File pdf = createPdf("unknown.pdf", List.of(
                "Some completely unrelated document text"
        ), null);

        assertThatThrownBy(() -> parser.parsePdf(pdf, null))
                .isInstanceOf(MalformedPdfException.class)
                .hasMessageContaining("unknown.pdf");
    }

    private File createPdf(String filename, List<String> lines, String password) throws IOException {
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
}
