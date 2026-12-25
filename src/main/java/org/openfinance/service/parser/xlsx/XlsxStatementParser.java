package org.openfinance.service.parser.xlsx;

import java.io.IOException;
import org.apache.poi.ss.usermodel.Workbook;
import org.openfinance.dto.ImportParseResult;
import org.openfinance.service.parser.ImportParseContext;

/** Strategy interface for bank-specific XLSX statement parsers. */
public interface XlsxStatementParser {

    String providerId();

    boolean supports(Workbook workbook, String fileName);

    ImportParseResult parse(Workbook workbook, String fileName, ImportParseContext context)
            throws IOException;
}
