package org.openfinance.dto;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Detailed view of a credit card statement, including real transactions, projections, and payments.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreditCardStatementDetailResponse {
    private CreditCardStatementSummaryResponse summary;
    private List<TransactionResponse> transactions;
    private List<ProjectedInstallmentResponse> projectedInstallments;
    private List<CreditCardStatementPaymentResponse> payments;
}
