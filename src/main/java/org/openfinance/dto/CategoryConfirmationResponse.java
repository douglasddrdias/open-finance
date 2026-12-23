package org.openfinance.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Summary returned after confirming pending transaction categories. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CategoryConfirmationResponse {
    private int confirmedCount;
    private int autoConfirmedByRuleCount;
    private Long createdRuleId;
    private String createdRuleName;
}
