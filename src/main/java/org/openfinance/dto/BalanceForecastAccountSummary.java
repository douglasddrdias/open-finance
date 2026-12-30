package org.openfinance.dto;

import java.math.BigDecimal;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.openfinance.entity.AccountType;

/** Account included in a balance forecast calculation. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BalanceForecastAccountSummary {
    private Long id;
    private String name;
    private AccountType type;
    private String currency;
    private BigDecimal currentBalance;
    private BigDecimal currentBalanceInBaseCurrency;
}
