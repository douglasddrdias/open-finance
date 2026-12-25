package org.openfinance.dto;

import java.math.BigDecimal;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Monthly aggregated future installment commitment for a credit card. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InstallmentCommitmentMonthResponse {
    private String referenceMonth;
    private BigDecimal totalAmount;
    private int installmentCount;
}
