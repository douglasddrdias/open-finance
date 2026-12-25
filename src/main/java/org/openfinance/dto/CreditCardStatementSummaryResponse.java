package org.openfinance.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.openfinance.entity.CreditCardStatementStatus;

/** Summary view of a single monthly credit card statement cycle. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreditCardStatementSummaryResponse {
    private Long id;
    private Long accountId;
    private String referenceMonth;
    private LocalDate periodStart;
    private LocalDate periodEnd;
    private LocalDate closingDate;
    private LocalDate dueDate;
    private CreditCardStatementStatus status;
    private BigDecimal purchasesTotal;
    private BigDecimal creditsTotal;
    private BigDecimal statementTotal;
    private BigDecimal declaredTotal;
    private BigDecimal paidAmount;
    private BigDecimal remainingAmount;
    private BigDecimal projectedInstallmentsTotal;
    private BigDecimal projectedTotal;
    private int transactionCount;
    private int projectedInstallmentCount;
    private boolean futureCycle;
}
