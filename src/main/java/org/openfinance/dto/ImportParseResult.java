package org.openfinance.dto;

import java.math.BigDecimal;
import java.util.List;
import lombok.Builder;
import lombok.Data;

/**
 * Encapsulates the result of parsing an import file, typically used for formats like OFX that
 * provide global meta-information (like account currency and ledger balance) alongside the list of
 * transactions.
 */
@Data
@Builder
public class ImportParseResult {
    /** The imported transactions parsed from the file. */
    private List<ImportedTransaction> transactions;

    /** The starting or closing ledger balance declared in the file, if any. */
    private BigDecimal ledgerBalance;

    /** Closing balances indexed by statement account number, including explicit zero values. */
    @Builder.Default private java.util.Map<String, BigDecimal> ledgerBalances = java.util.Map.of();

    /**
     * The global currency declared in the file, used as fallback when individual transactions omit
     * currency.
     */
    private String currency;

    /** Optional credit card statement metadata extracted from PDF, XLSX, or OFX statements. */
    private StatementMetadata statementMetadata;

    @Data
    @Builder
    public static class StatementMetadata {
        /** Billing reference month in YYYY-MM format. */
        private String referenceMonth;

        /** Statement closing date, if declared. */
        private java.time.LocalDate closingDate;

        /** Statement due date, if declared. */
        private java.time.LocalDate dueDate;

        /** Declared total amount of the statement (positive value). */
        private BigDecimal declaredTotal;

        /** True when the imported file explicitly represents an open (in-progress) statement. */
        private Boolean openStatement;
    }
}
