package org.openfinance.service.parser.pdf;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;
import org.openfinance.service.parser.ImportParseContext;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;

/** Extracts selectable text page by page from native PDF bank/card statements via Apache PDFBox. */
@Component
@RequiredArgsConstructor
@Slf4j
public class PdfTextExtractor {

    private static final int MAX_PAGES = 200;

    private final MessageSource messageSource;

    public PdfDocumentText extract(
            InputStream inputStream, String fileName, ImportParseContext context)
            throws IOException {
        Locale locale = context != null ? context.locale() : Locale.ENGLISH;
        byte[] bytes = inputStream.readAllBytes();
        if (bytes.length == 0) {
            throw new IllegalArgumentException(
                    message(
                            "error.import.pdf.noText",
                            locale,
                            "PDF file contains no readable text."));
        }

        try (PDDocument document = Loader.loadPDF(bytes)) {
            int totalPages = document.getNumberOfPages();
            if (totalPages > MAX_PAGES) {
                throw new IllegalArgumentException(
                        message(
                                "error.import.pdf.tooManyPages",
                                locale,
                                "PDF file exceeds maximum supported page count."));
            }

            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);

            List<String> pages = new ArrayList<>(totalPages);
            for (int page = 1; page <= totalPages; page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                pages.add(stripper.getText(document));
            }

            PdfDocumentText extracted = new PdfDocumentText(fileName, pages);
            if (!extracted.hasText()) {
                throw new IllegalArgumentException(
                        message(
                                "error.import.pdf.noText",
                                locale,
                                "PDF file contains no selectable text (scanned PDFs are not supported)."));
            }
            return extracted;
        } catch (InvalidPasswordException e) {
            log.warn("Rejected password-protected PDF '{}'", fileName);
            throw new IllegalArgumentException(
                    message(
                            "error.import.pdf.encrypted",
                            locale,
                            "Password-protected PDF files are not supported."),
                    e);
        }
    }

    private String message(String key, Locale locale, String fallback) {
        return messageSource.getMessage(key, null, fallback, locale);
    }
}
