package org.openfinance.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Daily aggregated point on the projected balance curve. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BalanceForecastPoint {
    private LocalDate date;
    private BigDecimal balance;
    private BigDecimal inflow;
    private BigDecimal outflow;
    private BigDecimal creditCardOutflow;
    private int eventCount;
}
