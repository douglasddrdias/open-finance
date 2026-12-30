package org.openfinance.dto;

import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Request payload to reconcile an unreconciled recurring occurrence with an existing transaction.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReconcileRecurringOccurrenceRequest {

    @NotNull(message = "{transaction.id.required}")
    private Long transactionId;
}
