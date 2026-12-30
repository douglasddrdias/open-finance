package org.openfinance.service.parser.pdf;

import java.util.List;

/** Extracted text representation of a PDF statement, split per page in reading order. */
public record PdfDocumentText(String fileName, List<String> pages) {

    public PdfDocumentText {
        pages = pages == null ? List.of() : List.copyOf(pages);
    }

    /**
     * Concatenates all pages separated by line breaks for signature detection and metadata search.
     */
    public String fullText() {
        return String.join("\n", pages);
    }

    public boolean hasText() {
        return pages.stream().anyMatch(page -> page != null && !page.isBlank());
    }
}
