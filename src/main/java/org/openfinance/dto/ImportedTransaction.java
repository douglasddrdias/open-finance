package org.openfinance.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.Singular;

/**
 * Data Transfer Object for imported transactions from QIF/OFX/CSV files.
 *
 * <p>This DTO represents a transaction extracted from an import file before it is mapped to the
 * application's Transaction entity. It includes all fields that can be parsed from various import
 * formats.
 *
 * <p>Requirements: - REQ-2.5.1.1: File Format Support - REQ-2.5.1.3: Import Validation
 *
 * @see org.openfinance.entity.Transaction
 */
@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class ImportedTransaction {

    /** Assigned by confirmation, including for rows from individual files in a batch. */
    @JsonIgnore private Long importSessionId;

    /** Transaction date (required) */
    private LocalDate transactionDate;

    /** Payee/merchant name (can be empty). Can be updated by AutoCategorization. */
    private String payee;

    /** Original Payee/merchant name parsed from the file before any modification. */
    private String originalPayee;

    /** Separate description supplied by formats such as CSV. */
    private String description;

    /** Only present when older parsers supplied different text to rule conditions. */
    private RuleText legacyRuleText;

    public record RuleText(String payee, String memo) {}

    public void useMemoForMissingPayee() {
        if ((payee == null || payee.isBlank()) && memo != null && !memo.isBlank()) {
            if (legacyRuleText == null) legacyRuleText = new RuleText(payee, memo);
            payee = memo;
        }
    }

    /** Text booked as Description, independent of subsequent payee or notes edits. */
    public String statementDescription() {
        if (description != null) return description;
        return originalPayee != null ? originalPayee : payee;
    }

    /** Transaction amount (required) Negative for expenses, positive for income */
    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private BigDecimal amount;

    /** Memo/notes/description */
    private String memo;

    /**
     * Category name from import file or suggested by system Can be null if not specified in file
     */
    private String category;

    /** Confidence score (0.0 to 1.0) if the category and payee were auto-assigned. */
    private Double categorizationConfidence;

    /** Cleared status from QIF Values: "cleared", "reconciled", "uncleared", null */
    private String clearedStatus;

    /** Check/reference number (optional) Used as import ID for duplicate detection */
    private String referenceNumber;

    /** False when an OFX reference is only a cheque number rather than a bank-issued FITID. */
    private Boolean authoritativeReference;

    /** Account name from import file Used to match against user's accounts */
    private String accountName;

    /**
     * QIF account type from the !Account T field or !Type directive (e.g., "Bank", "CCard", "Cash",
     * "Oth A", "Invst"). Used to map to the correct {@code AccountType} during account creation.
     */
    private String qifAccountType;

    /**
     * Source account ID from the import format, when available.
     *
     * <p>Used by high-fidelity importers (such as Skrooge JSON) to preserve stable account
     * relationships without relying on fuzzy name matching.
     */
    private Long sourceAccountId;

    /** Source account number from the import format, when available. */
    private String accountNumber;

    /** Line number in source file (for error reporting) */
    private Integer lineNumber;

    /**
     * Split transaction details (if applicable) For transactions split across multiple categories
     */
    @Builder.Default private List<SplitEntry> splits = new ArrayList<>();

    /** Validation errors for this transaction */
    @Builder.Default private List<String> validationErrors = new ArrayList<>();

    /** Whether this transaction is a potential duplicate */
    @Builder.Default private boolean potentialDuplicate = false;

    /** Whether this transaction needs user category confirmation after import. */
    @Builder.Default private boolean pendingConfirmation = false;

    /** Import source file name */
    private String sourceFileName;

    /** Stable file identity within a multi-file import, including identically named files. */
    private String sourceUploadId;

    /** Raw line from import file (for debugging) */
    private String rawData;

    /**
     * Currency code for this transaction (e.g., "USD", "EUR"). Null means the account/default
     * currency is assumed.
     */
    private String currency;

    /** Source monetary amount before a format-specific conversion into the account currency. */
    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private BigDecimal originalAmount;

    /** Currency of originalAmount; investment unit quantities are not currency amounts. */
    private String originalCurrency;

    /** Applied source-to-account ratio, not a claimed transaction-date market quote. */
    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private BigDecimal conversionRate;

    /** Source investment units, separate from the historical monetary amount. */
    private Long investmentUnitId;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private BigDecimal investmentQuantity;

    /** Stable security identity for QIF/OFX; kept separate from the editable payee. */
    private String investmentSecurity;

    private String investmentName;
    private org.openfinance.entity.AssetType investmentType;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private BigDecimal investmentPrice;

    /** True for trades that also move cash; false for holdings-only movements. */
    @Builder.Default private boolean investmentCash = false;

    /** Currency of the displayed source amount, resolved for rows without an explicit currency. */
    @com.fasterxml.jackson.annotation.JsonProperty(
            access = com.fasterxml.jackson.annotation.JsonProperty.Access.READ_ONLY)
    private String reviewCurrency;

    /**
     * Source balance delta derived from the import format's account balance table, when available.
     *
     * <p>Skrooge JSON exposes cumulative operation balances; the parser derives this per-operation
     * delta so imports can preserve source rows even when Open-Finance has no historical FX rate
     * for the operation currency/account currency pair.
     */
    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private BigDecimal sourceAccountBalanceDelta;

    /** Source category ID from the import format, when available. */
    private Long sourceCategoryId;

    /**
     * Indicates whether this imported transaction represents one side of a transfer between two
     * accounts.
     */
    @Builder.Default private boolean transfer = false;

    /** Stable key linking both sides of an imported transfer. */
    private String transferGroupKey;

    /** Destination account name for imported transfer transactions. */
    private String toAccountName;

    /** Resolved destination number, kept separate from its display name. */
    private String toAccountNumber;

    /** Native OFX transfer evidence; ownership is resolved before classifying it as internal. */
    private boolean ofxTransfer;

    private String ofxCounterpartyAccount;
    private String ofxTransferReference;

    /** True when the counter-leg also moves securities rather than cash. */
    private boolean holdingTransfer;

    /** QIF investment '$' field: cash transferred, not a category split. */
    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private BigDecimal transferAmount;

    /** Destination account source ID for imported transfer transactions. */
    private Long toAccountSourceId;

    /**
     * Tags associated with this transaction (e.g., from CSV "tags" column or QIF category classes).
     */
    @Builder.Default private List<String> tags = new ArrayList<>();

    /**
     * Raw payment method string from the import file (e.g., "Débit", "Crédit", "Virement").
     *
     * <p>Mapped to a {@link org.openfinance.entity.PaymentMethod} during import. Null when the
     * source file does not carry payment-mode information.
     */
    private String paymentMethod;

    /**
     * Institution (bank) name associated with the account, as read from the import file (e.g.,
     * Skrooge CSV "bank" column). Used to link the account to an institution during import.
     */
    private String institutionName;

    /**
     * Indicates whether this row represents an account opening balance rather than a regular
     * transaction.
     *
     * <p>Skrooge encodes opening balances with the synthetic date {@code 0000-00-00}. When this
     * flag is true, the transaction should be used to set the account's opening balance instead of
     * being persisted as a regular transaction.
     */
    @Builder.Default private boolean openingBalance = false;

    /** Billing reference month (YYYY-MM) for credit card statement imports. */
    private String statementReferenceMonth;

    /** Current installment number (1-based) for credit card installment purchases. */
    private Integer installmentNumber;

    /** Total installments for credit card installment purchases. */
    private Integer installmentTotal;

    /** Selected reconciliation link to an existing or upcoming recurring occurrence. */
    private RecurringMatch recurringMatch;

    /** Eligible recurring occurrence candidates within the rule's date tolerance window. */
    @Builder.Default private List<RecurringCandidate> recurringCandidates = new ArrayList<>();

    /**
     * Source operation ID grouping suboperations into a single logical operation (e.g., Skrooge CSV
     * "idtransaction" column). Used by the CSV parser to merge split suboperations before returning
     * the final transaction list. Not persisted.
     */
    @JsonIgnore private String sourceOperationId;

    /**
     * Prefixes that mark informational / advisory messages rather than blocking validation errors.
     * Messages with these prefixes are surfaced in the UI review step for transparency but must NOT
     * prevent a transaction from being imported via the {@link #hasErrors()} check.
     *
     * <ul>
     *   <li>{@code AUTO-MATCH:} — auto-categorisation hit from transaction history
     *   <li>{@code CATEGORY_SUGGESTION:} — fuzzy-matched category suggestion
     *   <li>{@code CATEGORY_UNKNOWN:} — category from file not found in user's list
     *   <li>{@code DUPLICATE:} — possible duplicate; handled separately by {@link #isDuplicate()}
     *       and the {@code skipDuplicates} flag
     * </ul>
     */
    private static final List<String> INFO_PREFIXES =
            List.of(
                    "AUTO-MATCH:",
                    "AI_MATCH:",
                    "AI_UNAVAILABLE:",
                    "CATEGORY_SUGGESTION:",
                    "CATEGORY_UNKNOWN:",
                    "DUPLICATE:",
                    "STATEMENT_RECONCILIATION:",
                    "RULE_MATCH:" // Requirement: REQ-TR-4.6 — informational rule-match annotation
                    // (non-blocking)
                    // Note: "RULE_SKIP:" is intentionally NOT listed here — it IS blocking
                    // (REQ-TR-4.7)
                    );

    /** Add a validation error (or an informational annotation). */
    public void addValidationError(String error) {
        this.validationErrors.add(error);
    }

    /**
     * Check if transaction has <em>blocking</em> validation errors.
     *
     * <p>Informational annotations written by the auto-categorisation and duplicate-detection
     * helpers (prefixed with {@code AUTO-MATCH:}, {@code CATEGORY_SUGGESTION:}, {@code
     * CATEGORY_UNKNOWN:}) are stored in the same list for UI display purposes but are
     * <strong>not</strong> considered errors for import filtering. Only entries that do not start
     * with a known informational prefix are treated as real errors.
     */
    public boolean hasErrors() {
        return validationErrors.stream()
                .anyMatch(e -> INFO_PREFIXES.stream().noneMatch(e::startsWith));
    }

    @JsonIgnore
    public boolean isSkippedByRule() {
        return validationErrors.stream().anyMatch(error -> error.startsWith("RULE_SKIP:"));
    }

    /** Check if transaction is a split transaction */
    @JsonIgnore
    public boolean isSplitTransaction() {
        return splits != null && !splits.isEmpty();
    }

    /** Check if this imported row is configured to link to a recurring occurrence on confirm. */
    @JsonIgnore
    public boolean isRecurringLinked() {
        return recurringMatch != null && recurringMatch.getAction() == RecurringMatchAction.LINK;
    }

    /**
     * Whether a recurring match refers to an already-posted occurrence or the next scheduled one.
     */
    public enum RecurringMatchKind {
        EXISTING_OCCURRENCE,
        UPCOMING_OCCURRENCE
    }

    /** Action to take on import confirmation for a row matched to a recurring occurrence. */
    public enum RecurringMatchAction {
        LINK,
        IMPORT_NEW
    }

    /** Candidate recurring occurrence (existing or upcoming) eligible to link to this row. */
    @Data
    @Builder(toBuilder = true)
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RecurringCandidate {
        private RecurringMatchKind kind;
        private Long transactionId;
        private Long recurringTransactionId;
        private String ruleDescription;
        private String rulePayee;
        private LocalDate expectedDate;

        @JsonFormat(shape = JsonFormat.Shape.STRING)
        private BigDecimal expectedAmount;

        /** Bank absolute amount minus expected absolute amount. */
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        private BigDecimal amountDiff;

        /** Signed day difference (bank date minus expected date). */
        private long dateDiffDays;
    }

    /** Selected reconciliation choice linking an imported row to a recurring occurrence. */
    @Data
    @Builder(toBuilder = true)
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RecurringMatch {
        private RecurringMatchKind kind;
        private Long transactionId;
        private Long recurringTransactionId;
        private String ruleDescription;
        private LocalDate expectedDate;

        @JsonFormat(shape = JsonFormat.Shape.STRING)
        private BigDecimal expectedAmount;

        /** Bank absolute amount minus expected absolute amount. */
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        private BigDecimal amountDiff;

        private boolean autoMatched;
        private RecurringMatchAction action;
    }

    /** Represents a split entry in a split transaction */
    @Data
    @Builder(toBuilder = true)
    @NoArgsConstructor
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    public static class SplitEntry {
        /** Tags assigned to this source split, independent of transaction-wide tags. */
        @Singular private List<String> tags;

        public List<String> getTags() {
            return tags == null ? List.of() : List.copyOf(tags);
        }

        public void setTags(List<String> tags) {
            this.tags = tags == null ? List.of() : List.copyOf(tags);
        }

        /** Category for this split */
        private String category;

        /** Memo for this split */
        private String memo;

        /** Source category ID from the import format, when available. */
        private Long sourceCategoryId;

        /** Amount for this split */
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        private BigDecimal amount;
    }
}
