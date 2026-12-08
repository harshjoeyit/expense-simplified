package io.github.harshjoeyit.core.parse.util;

import io.github.harshjoeyit.core.parse.exception.MalformedPdfException;
import io.github.harshjoeyit.core.parse.exception.PdfPasswordException;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;

import java.io.File;
import java.io.IOException;

/**
 * Shared PDF loading and text-extraction helpers backed by Apache PDFBox.
 */
@Slf4j
public final class PdfUtil {

    private PdfUtil() {
    }

    /**
     * Loads a PDF file (using {@code password} when provided) and extracts text sorted by page position.
     *
     * @throws PdfPasswordException  if the PDF is encrypted and requires a password or the given password failed
     * @throws MalformedPdfException if the file cannot be parsed as a valid PDF
     */
    public static String extractText(File file, String password) {
        if (file == null || !file.exists() || !file.isFile()) {
            throw new IllegalArgumentException("PDF file does not exist: " + (file != null ? file.getAbsolutePath() : "null"));
        }

        boolean hasPassword = password != null && !password.isEmpty();
        String effectivePassword = hasPassword ? password : "";

        try (PDDocument document = Loader.loadPDF(file, effectivePassword)) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            return stripper.getText(document);
        } catch (InvalidPasswordException e) {
            String message = hasPassword
                    ? "Incorrect PDF password for file: " + file.getName()
                    : "PDF file is password-protected: " + file.getName();
            log.debug("{}", message);
            throw new PdfPasswordException(message, hasPassword, e);
        } catch (IOException e) {
            // PDFBox throws IOException for corrupt headers/streams; distinguish from missing-file errors
            log.error("Failed to read PDF file '{}': {}", file.getName(), e.getMessage(), e);
            throw new MalformedPdfException("Unable to read PDF file '" + file.getName() + "': " + e.getMessage(), e);
        }
    }
}
