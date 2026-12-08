package io.github.harshjoeyit.core.parse.util;

import io.github.harshjoeyit.core.parse.exception.MalformedPdfException;
import io.github.harshjoeyit.core.parse.exception.PdfPasswordException;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PdfUtilTest {

    @TempDir
    Path tempDir;

    @Test
    void extractText_readsUnlockedPdf() throws Exception {
        File pdfFile = createPdf("statement.pdf", "ICICI Bank Credit Card", null);

        String text = PdfUtil.extractText(pdfFile, null);

        assertThat(text).contains("ICICI Bank Credit Card");
    }

    @Test
    void extractText_throwsPdfPasswordException_whenEncryptedAndNoPasswordProvided() throws Exception {
        File pdfFile = createPdf("locked.pdf", "Secret Statement", "secret123");

        assertThatThrownBy(() -> PdfUtil.extractText(pdfFile, null))
                .isInstanceOf(PdfPasswordException.class)
                .satisfies(ex -> assertThat(((PdfPasswordException) ex).isIncorrectPassword()).isFalse());
    }

    @Test
    void extractText_throwsPdfPasswordExceptionWithIncorrectFlag_whenWrongPasswordProvided() throws Exception {
        File pdfFile = createPdf("locked-wrong.pdf", "Secret Statement", "secret123");

        assertThatThrownBy(() -> PdfUtil.extractText(pdfFile, "wrongpass"))
                .isInstanceOf(PdfPasswordException.class)
                .satisfies(ex -> assertThat(((PdfPasswordException) ex).isIncorrectPassword()).isTrue());
    }

    @Test
    void extractText_unlocksEncryptedPdf_whenCorrectPasswordProvided() throws Exception {
        File pdfFile = createPdf("locked-ok.pdf", "Unlocked Content 123", "secret123");

        String text = PdfUtil.extractText(pdfFile, "secret123");

        assertThat(text).contains("Unlocked Content 123");
    }

    @Test
    void extractText_throwsMalformedPdfException_whenFileIsNotAPdf() throws Exception {
        File badFile = Files.writeString(tempDir.resolve("not-a-pdf.pdf"), "plain text").toFile();

        assertThatThrownBy(() -> PdfUtil.extractText(badFile, null))
                .isInstanceOf(MalformedPdfException.class);
    }

    private File createPdf(String filename, String content, String userPassword) throws IOException {
        File file = tempDir.resolve(filename).toFile();
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            try (PDPageContentStream stream = new PDPageContentStream(doc, page)) {
                stream.beginText();
                stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                stream.newLineAtOffset(50, 700);
                stream.showText(content);
                stream.endText();
            }
            if (userPassword != null) {
                AccessPermission ap = new AccessPermission();
                StandardProtectionPolicy policy = new StandardProtectionPolicy("owner-" + userPassword, userPassword, ap);
                policy.setEncryptionKeyLength(128);
                doc.protect(policy);
            }
            doc.save(file);
        }
        return file;
    }
}
