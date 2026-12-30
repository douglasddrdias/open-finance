package org.openfinance.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Virtual future balance projection response for cash accounts. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BalanceForecastResponse {
    private String currency;
    private String baseCurrency;
    private LocalDate startDate;
    private LocalDate endDate;
    private int days;
    private Long accountId;
    private boolean includeCreditCards;
    private boolean creditCardsApplied;
    private BigDecimal startingBalance;
    private BigDecimal endingBalance;
    private BigDecimal netChange;
    private BigDecimal netChangePercentage;
    private BigDecimal lowestBalance;
    private LocalDate lowestBalanceDate;
    private BigDecimal totalInflows;
    private BigDecimal totalOutflows;
    private BigDecimal totalCreditCardOutflows;
    private boolean hasNegativeBalance;
    private List<BalanceForecastAccountSummary> includedAccounts;
    private List<BalanceForecastPoint> points;
    private List<BalanceForecastEvent> events;
}
