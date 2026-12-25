package org.openfinance.service;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import org.openfinance.dto.InstallmentCommitmentMonthResponse;
import org.openfinance.dto.ProjectedInstallmentResponse;
import org.openfinance.entity.Account;

/** Computes virtual future credit card installments without persisting future transactions. */
public interface CreditCardInstallmentProjectionService {

    /** Returns virtual installments projected for the specified future/current reference month. */
    List<ProjectedInstallmentResponse> projectForMonth(
            Long userId, Account cardAccount, YearMonth targetMonth);

    /** Returns all future projected installments grouped by reference month (YYYY-MM). */
    Map<YearMonth, List<ProjectedInstallmentResponse>> projectFutureByMonth(
            Long userId, Account cardAccount, YearMonth afterMonth, int monthsAhead);

    /** Returns the sum of all projected future installments after the given month. */
    BigDecimal calculateCommittedFutureInstallments(
            Long userId, Account cardAccount, YearMonth currentCycleMonth);

    /** Returns monthly aggregated future commitments for the next {@code monthsAhead} months. */
    List<InstallmentCommitmentMonthResponse> getMonthlyCommitments(
            Long userId, Account cardAccount, YearMonth startMonth, int monthsAhead);
}
