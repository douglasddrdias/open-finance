package org.openfinance.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.openfinance.dto.CreditCardOverviewResponse;
import org.openfinance.dto.CreditCardStatementDetailResponse;
import org.openfinance.dto.CreditCardStatementSummaryResponse;
import org.openfinance.dto.InstallmentCommitmentMonthResponse;
import org.openfinance.dto.LinkStatementPaymentRequest;
import org.openfinance.dto.PayCreditCardStatementRequest;
import org.openfinance.dto.TransactionResponse;
import org.openfinance.entity.Account;
import org.openfinance.entity.CreditCardStatement;

/** Service for managing credit card billing statements, limit utilization, and payments. */
public interface CreditCardStatementService {

    List<CreditCardOverviewResponse> listCardOverviews(Long userId);

    CreditCardOverviewResponse getCardOverview(Long userId, Long accountId);

    List<CreditCardStatementSummaryResponse> listStatements(
            Long userId, Long accountId, int futureMonths);

    CreditCardStatementDetailResponse getStatementDetail(
            Long userId, Long accountId, String referenceMonth);

    CreditCardStatementDetailResponse ensureStatement(
            Long userId, Long accountId, String referenceMonth);

    CreditCardStatementDetailResponse closeStatement(Long userId, Long statementId);

    CreditCardStatementDetailResponse reopenStatement(Long userId, Long statementId);

    CreditCardStatementDetailResponse payStatement(
            Long userId, Long statementId, PayCreditCardStatementRequest request);

    CreditCardStatementDetailResponse linkPayment(
            Long userId, Long statementId, LinkStatementPaymentRequest request);

    CreditCardStatementDetailResponse unlinkPayment(
            Long userId, Long statementId, Long paymentId);

    List<TransactionResponse> findCandidatePayments(Long userId, Long statementId);

    List<InstallmentCommitmentMonthResponse> getMonthlyCommitments(
            Long userId, Long accountId, int monthsAhead);

    /**
     * Gets or creates a monthly statement for an imported or manual credit card cycle, optionally
     * updating declared metadata from an imported file.
     */
    CreditCardStatement upsertStatementFromImport(
            Long userId,
            Account cardAccount,
            YearMonth referenceMonth,
            LocalDate closingDate,
            LocalDate dueDate,
            BigDecimal declaredTotal,
            Boolean openStatement,
            Long importSessionId);
}
