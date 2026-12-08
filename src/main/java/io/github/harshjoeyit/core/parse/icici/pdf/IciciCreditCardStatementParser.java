package io.github.harshjoeyit.core.parse.icici.pdf;

import io.github.harshjoeyit.core.model.NormalizedTransaction;
import io.github.harshjoeyit.core.parse.PdfParser;
import io.github.harshjoeyit.core.parse.exception.MalformedPdfException;
import io.github.harshjoeyit.core.parse.exception.PdfPasswordException;
import io.github.harshjoeyit.core.parse.util.PdfUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.util.List;

/**
 * Coordinates ICICI Bank credit card PDF parsing by trying the annual and monthly
 * statement parsers in order after extracting the PDF text once.
 */
@Slf4j
@Service
public class IciciCreditCardStatementParser implements PdfParser {

    private final IciciCreditCardAnnualStatementParser annualParser;
    private final IciciCreditCardMonthlyStatementParser monthlyParser;

    public IciciCreditCardStatementParser(
            IciciCreditCardAnnualStatementParser annualParser,
            IciciCreditCardMonthlyStatementParser monthlyParser
    ) {
        this.annualParser = annualParser;
        this.monthlyParser = monthlyParser;
    }

    @Override
    public List<NormalizedTransaction> parsePdf(File file, String password)
            throws PdfPasswordException, MalformedPdfException {
        String text = PdfUtil.extractText(file, password);
        return parseExtractedText(text, file.getName());
    }

    List<NormalizedTransaction> parseExtractedText(String text, String fileName) {
        List<NormalizedTransaction> annualResult = tryAnnual(text);
        if (!annualResult.isEmpty()) {
            return annualResult;
        }

        List<NormalizedTransaction> monthlyResult = tryMonthly(text);
        if (!monthlyResult.isEmpty()) {
            return monthlyResult;
        }

        throw new MalformedPdfException(
                "No ICICI credit card transactions could be parsed from PDF: " + fileName
        );
    }

    private List<NormalizedTransaction> tryAnnual(String text) {
        try {
            return annualParser.parseText(text);
        } catch (MalformedPdfException e) {
            log.debug("Annual ICICI PDF parser did not match: {}", e.getMessage());
            return List.of();
        }
    }

    private List<NormalizedTransaction> tryMonthly(String text) {
        try {
            return monthlyParser.parseText(text);
        } catch (MalformedPdfException e) {
            log.debug("Monthly ICICI PDF parser did not match: {}", e.getMessage());
            return List.of();
        }
    }
}
