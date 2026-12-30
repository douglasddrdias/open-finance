package org.openfinance.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Virtual projection of a future credit card installment (never persisted as a real transaction).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProjectedInstallmentResponse {
    private Long sourceTransactionId;
    private String installmentGroupId;
    private String referenceMonth;
    private LocalDate originalPurchaseDate;
    private String payee;
    private String description;
    private String categoryName;
    private BigDecimal amount;
    private String currency;
    private int installmentNumber;
    private int installmentTotal;
    private String tags;
}
