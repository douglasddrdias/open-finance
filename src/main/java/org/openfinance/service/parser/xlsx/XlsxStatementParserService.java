package org.openfinance.service.parser.xlsx;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.openfinance.dto.ImportParseResult;
import org.openfinance.service.parser.ImportParseContext;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Service;

/** Routes uploaded XLSX statements to the first registered {@link XlsxStatementParser}. */
@Service
@RequiredArgsConstructor
@Slf4j
public class XlsxStatementParserService {

    private final List<XlsxStatementParser> parsers;
    private final MessageSource messageSource;

    public ImportParseResult parseFile(
            InputStream inputStream, String fileName, ImportParseContext context)
            throws IOException {
        try (Workbook workbook = WorkbookFactory.create(inputStream)) {
            for (XlsxStatementParser parser : parsers) {
                if (parser.supports(workbook, fileName)) {
                    log.info(
                            "Matched XLSX statement '{}' with parser '{}'",
                            fileName,
                            parser.providerId());
                    return parser.parse(workbook, fileName, context);
                }
            }
        }
        Locale locale = context != null ? context.locale() : Locale.ENGLISH;
        String error =
                messageSource.getMessage(
                        "error.import.xlsx.unsupported",
                        null,
                        "Unsupported XLSX statement format. Currently supported: Itaú credit card statement.",
                        locale);
        throw new IllegalArgumentException(error);
    }
}
