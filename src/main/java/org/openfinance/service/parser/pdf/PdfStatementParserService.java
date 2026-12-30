package org.openfinance.service.parser.pdf;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.openfinance.dto.ImportParseResult;
import org.openfinance.service.parser.ImportParseContext;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Service;

/**
 * Routes uploaded PDF statements to the first registered {@link PdfStatementParser} that matches.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PdfStatementParserService {

    private final PdfTextExtractor textExtractor;
    private final List<PdfStatementParser> parsers;
    private final MessageSource messageSource;

    public ImportParseResult parseFile(
            InputStream inputStream, String fileName, ImportParseContext context)
            throws IOException {
        PdfDocumentText document = textExtractor.extract(inputStream, fileName, context);
        for (PdfStatementParser parser : parsers) {
            if (parser.supports(document)) {
                log.info(
                        "Matched PDF statement '{}' with parser '{}'",
                        fileName,
                        parser.providerId());
                return parser.parse(document, context);
            }
        }
        Locale locale = context != null ? context.locale() : Locale.ENGLISH;
        String error =
                messageSource.getMessage(
                        "error.import.pdf.unsupported",
                        null,
                        "Unsupported PDF statement format. Currently supported: Banco do Brasil Ourocard.",
                        locale);
        throw new IllegalArgumentException(error);
    }
}
