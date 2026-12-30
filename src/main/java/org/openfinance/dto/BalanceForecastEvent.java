package org.openfinance.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Individual projected cash event (recurring transaction or credit card statement). */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BalanceForecastEvent {
    private LocalDate date;
    private BalanceForecastSourceType sourceType;
    private String title;
    private Long accountId;
    private String accountName;

    /** Signed amount in the event's native currency (positive inflow, negative outflow). */
    private BigDecimal amount;

    private String currency;

    /** Signed amount converted into the forecast response currency. */
    private BigDecimal amountInBaseCurrency;

    /** Running balance in the forecast response currency immediately after this event. */
    private BigDecimal balanceAfter;

    private Long recurringTransactionId;
    private String statementReferenceMonth;
}
