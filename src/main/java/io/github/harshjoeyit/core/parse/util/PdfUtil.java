package io.github.harshjoeyit.core.parse.util;

import io.github.harshjoeyit.core.parse.exception.MalformedPdfException;
import io.github.harshjoeyit.core.parse.exception.PdfPasswordException;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

import java.io.File;
import java.io.IOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Shared PDF loading and text/coordinate extraction helpers backed by Apache PDFBox.
 */
@Slf4j
public final class PdfUtil {

    // Group glyphs within 2pt vertically so slight baseline jitter stays on the same visual line
    private static final float LINE_Y_TOLERANCE = 2.0f;
    // Gaps wider than ~2.2 normal spaces (at least 6pt) mark a column boundary instead of a word space
    private static final float COLUMN_GAP_SPACE_MULTIPLIER = 2.2f;
    private static final float MIN_COLUMN_GAP_POINTS = 6.0f;
    private static final float WORD_SPACE_MULTIPLIER = 0.45f;

    private PdfUtil() {
    }

    /**
     * A contiguous text cell on a PDF page along with its horizontal and vertical coordinates.
     */
    public record PdfTextSpan(
            int pageNumber,
            float y,
            float startX,
            float endX,
            String text
    ) {
        public float centerX() {
            return (startX + endX) / 2.0f;
        }
    }

    /**
     * A visual row on a PDF page composed of left-to-right column spans.
     */
    public record PdfLine(
            int pageNumber,
            float y,
            List<PdfTextSpan> spans
    ) { }

    @FunctionalInterface
    private interface DocumentReader<T> {
        T read(PDDocument document) throws IOException;
    }

    /**
     * Loads a PDF file (using {@code password} when provided) and extracts text sorted by page position.
     *
     * @throws PdfPasswordException  if the PDF is encrypted and requires a password or the given password failed
     * @throws MalformedPdfException if the file cannot be parsed as a valid PDF
     */
    public static String extractText(File file, String password) {
        return withDocument(file, password, document -> {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            return stripper.getText(document);
        });
    }

    /**
     * Loads a PDF file and extracts visual lines split into horizontal cell spans with X/Y coordinates.
     * Useful when table columns (such as Withdrawal vs. Deposit) are unsigned/empty and only distinguishable
     * by X-position of the column.
     */
    public static List<PdfLine> extractLines(File file, String password) {
        return withDocument(file, password, document -> {
            CoordinateLineStripper stripper = new CoordinateLineStripper();
            stripper.setSortByPosition(true);
            stripper.writeText(document, Writer.nullWriter());
            return stripper.getLines();
        });
    }

    private static <T> T withDocument(File file, String password, DocumentReader<T> reader) {
        if (file == null || !file.exists() || !file.isFile()) {
            throw new IllegalArgumentException("PDF file does not exist: " + (file != null ? file.getAbsolutePath() : "null"));
        }

        boolean hasPassword = password != null && !password.isEmpty();
        String effectivePassword = hasPassword ? password : "";

        try (PDDocument document = Loader.loadPDF(file, effectivePassword)) {
            return reader.read(document);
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

    private static final class CoordinateLineStripper extends PDFTextStripper {
        private final List<PdfLine> lines = new ArrayList<>();
        private final List<TextPosition> currentPagePositions = new ArrayList<>();

        private CoordinateLineStripper() {
            super();
        }

        @Override
        protected void startPage(PDPage page) throws IOException {
            currentPagePositions.clear();
            super.startPage(page);
        }

        @Override
        protected void writeString(String text, List<TextPosition> textPositions) {
            if (textPositions != null) {
                currentPagePositions.addAll(textPositions);
            }
        }

        @Override
        protected void endPage(PDPage page) throws IOException {
            lines.addAll(buildPageLines(getCurrentPageNo(), currentPagePositions));
            currentPagePositions.clear();
            super.endPage(page);
        }

        List<PdfLine> getLines() {
            return lines;
        }
    }

    static List<PdfLine> buildPageLines(int pageNumber, List<TextPosition> positions) {
        if (positions == null || positions.isEmpty()) {
            return List.of();
        }

        List<TextPosition> sorted = new ArrayList<>(positions);
        sorted.sort(Comparator.comparingDouble(TextPosition::getYDirAdj)
                .thenComparingDouble(TextPosition::getXDirAdj));

        List<List<TextPosition>> rowBuckets = new ArrayList<>();
        List<Float> rowYs = new ArrayList<>();

        for (TextPosition tp : sorted) {
            float y = tp.getYDirAdj();
            if (rowBuckets.isEmpty() || Math.abs(y - rowYs.get(rowYs.size() - 1)) > LINE_Y_TOLERANCE) {
                List<TextPosition> bucket = new ArrayList<>();
                bucket.add(tp);
                rowBuckets.add(bucket);
                rowYs.add(y);
            } else {
                rowBuckets.get(rowBuckets.size() - 1).add(tp);
            }
        }

        List<PdfLine> result = new ArrayList<>(rowBuckets.size());
        for (int i = 0; i < rowBuckets.size(); i++) {
            List<PdfTextSpan> spans = buildRowSpans(pageNumber, rowYs.get(i), rowBuckets.get(i));
            if (!spans.isEmpty()) {
                result.add(new PdfLine(pageNumber, rowYs.get(i), spans));
            }
        }
        return result;
    }

    private static List<PdfTextSpan> buildRowSpans(int pageNumber, float rowY, List<TextPosition> rowPositions) {
        rowPositions.sort(Comparator.comparingDouble(TextPosition::getXDirAdj));

        List<PdfTextSpan> spans = new ArrayList<>();
        StringBuilder currentText = new StringBuilder();
        float spanStartX = 0;
        float prevEndX = 0;

        for (TextPosition tp : rowPositions) {
            String glyph = tp.getUnicode();
            // Skip whitespace glyphs; the next visible character's x-gap handles both word spaces and column splits
            if (glyph == null || glyph.isBlank()) {
                continue;
            }

            float x = tp.getXDirAdj();
            float endX = x + Math.max(tp.getWidthDirAdj(), 0.0f);
            float spaceWidth = resolveSpaceWidth(tp);

            if (currentText.isEmpty()) {
                spanStartX = x;
                currentText.append(glyph);
                prevEndX = endX;
                continue;
            }

            float gap = x - prevEndX;
            float columnThreshold = Math.max(spaceWidth * COLUMN_GAP_SPACE_MULTIPLIER, MIN_COLUMN_GAP_POINTS);

            if (gap > columnThreshold) {
                spans.add(new PdfTextSpan(pageNumber, rowY, spanStartX, prevEndX, currentText.toString().trim()));
                currentText.setLength(0);
                spanStartX = x;
            } else if (gap > spaceWidth * WORD_SPACE_MULTIPLIER) {
                currentText.append(' ');
            }

            currentText.append(glyph);
            prevEndX = Math.max(prevEndX, endX);
        }

        if (!currentText.isEmpty()) {
            spans.add(new PdfTextSpan(pageNumber, rowY, spanStartX, prevEndX, currentText.toString().trim()));
        }
        return spans;
    }

    private static float resolveSpaceWidth(TextPosition tp) {
        float w = tp.getWidthOfSpace();
        // Some embedded PDF fonts omit space glyph widths (returning 0 or NaN); estimate ~30% of font size
        if (Float.isNaN(w) || w <= 0.5f) {
            float fontSize = tp.getFontSizeInPt();
            return fontSize > 0 ? fontSize * 0.3f : 3.0f;
        }
        return w;
    }
}
