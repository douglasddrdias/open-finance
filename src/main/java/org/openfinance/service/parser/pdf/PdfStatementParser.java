package org.openfinance.service.parser.pdf;

import org.openfinance.dto.ImportParseResult;
import org.openfinance.service.parser.ImportParseContext;

/** Extensible contract for parsing native-text PDF bank and credit card statements. */
public interface PdfStatementParser {

    /** Stable identifier for this statement parser (e.g., {@code bb-ourocard}). */
    String providerId();

    /** Returns {@code true} when the extracted PDF text matches this issuer's layout. */
    boolean supports(PdfDocumentText document);

    /** Parses the statement pages into normalized {@link ImportParseResult} transactions. */
    ImportParseResult parse(PdfDocumentText document, ImportParseContext context);
}
