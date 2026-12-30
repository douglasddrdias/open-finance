package org.openfinance.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Request payload to confirm pending transaction categories and optionally create a matching rule.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CategoryConfirmationRequest {

    @NotEmpty(message = "{transaction.ids.notempty}")
    private List<Long> transactionIds;

    /** Target category (or subcategory) ID. When null, keeps the transaction's current category. */
    private Long categoryId;

    /** Optional rule to persist so future imports automatically map similar merchants. */
    @Valid private CreateRuleOption createRule;

    public enum MatchMode {
        EXACT,
        CONTAINS
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CreateRuleOption {

        @NotNull private MatchMode mode;

        @NotBlank
        @Size(max = 255)
        private String matchText;

        @Size(max = 100)
        private String ruleName;

        /**
         * When true, also categorizes and confirms other pending transactions matching this rule.
         */
        @Builder.Default private boolean applyToOtherPending = true;
    }
}
