package io.github.harshjoeyit.core.parse;

import io.github.harshjoeyit.core.model.NormalizedTransaction;
import io.github.harshjoeyit.core.parse.exception.MalformedPdfException;
import io.github.harshjoeyit.core.parse.exception.PdfPasswordException;

import java.io.File;
import java.io.IOException;
import java.util.List;

public interface PdfParser {

    /**
     * Parses a PDF statement into a list of normalized transactions.
     * All parsed transactions must have absolute (non-negative) amount values,
     * with flow direction denoted solely by their {@code TxnDirection} field.
     *
     * @param file     PDF statement file
     * @param password optional password for encrypted PDFs (nullable)
     */
    List<NormalizedTransaction> parsePdf(File file, String password)
            throws IOException, PdfPasswordException, MalformedPdfException;
}
