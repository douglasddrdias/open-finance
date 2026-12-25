package org.openfinance.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Request payload to link an existing payment/transfer transaction to a credit card statement. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LinkStatementPaymentRequest {

    @NotNull(message = "{creditCard.payment.transactionId.required}")
    private Long transactionId;

    @NotNull(message = "{creditCard.payment.amount.positive}")
    @DecimalMin(
            value = "0",
            inclusive = false,
            message = "{creditCard.payment.amount.positive}")
    @Digits(integer = 26, fraction = 18, message = "{transaction.amount.digits}")
    private BigDecimal amountApplied;
}
