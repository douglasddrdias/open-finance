package org.openfinance.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Payment applied to a credit card statement. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreditCardStatementPaymentResponse {
    private Long id;
    private Long statementId;
    private Long transactionId;
    private BigDecimal amountApplied;
    private LocalDate paymentDate;
    private String description;
    private String sourceAccountName;
    private LocalDateTime createdAt;
}
