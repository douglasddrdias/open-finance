package org.openfinance.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Request payload to pay a credit card statement via a linked checking-to-card transfer. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PayCreditCardStatementRequest {

    @NotNull(message = "{creditCard.payment.sourceAccount.required}")
    private Long sourceAccountId;

    @NotNull(message = "{creditCard.payment.amount.positive}")
    @DecimalMin(
            value = "0",
            inclusive = false,
            message = "{creditCard.payment.amount.positive}")
    @Digits(integer = 26, fraction = 18, message = "{transaction.amount.digits}")
    private BigDecimal amount;

    @NotNull(message = "{creditCard.payment.date.required}")
    private LocalDate paymentDate;

    @Size(max = 500)
    private String notes;
}
