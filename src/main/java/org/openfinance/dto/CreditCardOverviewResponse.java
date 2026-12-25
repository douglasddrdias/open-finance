package org.openfinance.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Summary of a credit card account, its credit limit utilization, and active statement. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreditCardOverviewResponse {
    private Long accountId;
    private String accountName;
    private String accountNumber;
    private String currency;
    private String institutionName;
    private BigDecimal currentBalance;
    private BigDecimal creditLimit;
    private BigDecimal currentDebt;
    private BigDecimal committedFutureInstallments;
    private BigDecimal usedLimit;
    private BigDecimal availableLimit;
    private BigDecimal utilizationPercent;
    private Integer statementClosingDay;
    private Integer statementDueDay;
    private LocalDate bestPurchaseDate;
    private CreditCardStatementSummaryResponse currentStatement;
}
