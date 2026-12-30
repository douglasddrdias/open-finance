package org.openfinance.service;

import java.util.List;
import org.openfinance.dto.TransactionResponse;

/** Manages listing and manual post-import reconciliation of recurring transaction occurrences. */
public interface RecurringReconciliationService {

    List<TransactionResponse> listOccurrences(Long userId, Long recurringId);

    List<TransactionResponse> findCandidates(Long userId, Long recurringId, Long occurrenceId);

    TransactionResponse reconcileOccurrence(
            Long userId, Long recurringId, Long occurrenceId, Long bankTransactionId);

    List<TransactionResponse> findUpcomingCandidates(Long userId, Long recurringId);

    TransactionResponse reconcileUpcomingOccurrence(
            Long userId, Long recurringId, Long bankTransactionId);
}
