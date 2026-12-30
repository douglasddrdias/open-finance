package org.openfinance.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.openfinance.dto.CreditCardOverviewResponse;
import org.openfinance.dto.CreditCardStatementDetailResponse;
import org.openfinance.dto.CreditCardStatementPaymentResponse;
import org.openfinance.dto.CreditCardStatementSummaryResponse;
import org.openfinance.dto.InstallmentCommitmentMonthResponse;
import org.openfinance.dto.LinkStatementPaymentRequest;
import org.openfinance.dto.PayCreditCardStatementRequest;
import org.openfinance.dto.ProjectedInstallmentResponse;
import org.openfinance.dto.TransactionRequest;
import org.openfinance.dto.TransactionResponse;
import org.openfinance.entity.Account;
import org.openfinance.entity.AccountType;
import org.openfinance.entity.Category;
import org.openfinance.entity.CreditCardStatement;
import org.openfinance.entity.CreditCardStatementPayment;
import org.openfinance.entity.CreditCardStatementStatus;
import org.openfinance.entity.Transaction;
import org.openfinance.entity.TransactionType;
import org.openfinance.exception.AccountNotFoundException;
import org.openfinance.exception.InvalidTransactionException;
import org.openfinance.exception.ResourceNotFoundException;
import org.openfinance.mapper.TransactionMapper;
import org.openfinance.repository.AccountRepository;
import org.openfinance.repository.CategoryRepository;
import org.openfinance.repository.CreditCardStatementPaymentRepository;
import org.openfinance.repository.CreditCardStatementRepository;
import org.openfinance.repository.TransactionRepository;
import org.openfinance.util.ReportingClock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
@RequiredArgsConstructor
@Slf4j
public class CreditCardStatementServiceImpl implements CreditCardStatementService {

    private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");

    private final AccountRepository accountRepository;
    private final CreditCardStatementRepository statementRepository;
    private final CreditCardStatementPaymentRepository paymentRepository;
    private final TransactionRepository transactionRepository;
    private final CategoryRepository categoryRepository;
    private final TransactionMapper transactionMapper;
    private final TransactionService transactionService;
    private final CreditCardInstallmentProjectionService projectionService;

    @Override
    @Transactional(readOnly = true)
    public List<CreditCardOverviewResponse> listCardOverviews(Long userId) {
        List<Account> cards =
                accountRepository.findByUserId(userId).stream()
                        .filter(a -> Boolean.TRUE.equals(a.getIsActive()))
                        .filter(a -> a.getType() == AccountType.CREDIT_CARD)
                        .sorted(
                                Comparator.comparing(
                                        Account::getName,
                                        Comparator.nullsLast(String::compareToIgnoreCase)))
                        .toList();
        List<CreditCardOverviewResponse> result = new ArrayList<>(cards.size());
        for (Account card : cards) {
            result.add(buildCardOverview(userId, card));
        }
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public CreditCardOverviewResponse getCardOverview(Long userId, Long accountId) {
        Account card = requireCreditCardAccount(userId, accountId);
        return buildCardOverview(userId, card);
    }

    @Override
    @Transactional(readOnly = true)
    public List<CreditCardStatementSummaryResponse> listStatements(
            Long userId, Long accountId, int futureMonths) {
        Account card = requireCreditCardAccount(userId, accountId);
        LocalDate today = ReportingClock.today();
        YearMonth currentMonth =
                CreditCardCycleCalculator.referenceMonthForDate(
                        today, card.getStatementClosingDay(), card.getStatementDueDay());

        Map<YearMonth, CreditCardStatement> persistedByMonth = new LinkedHashMap<>();
        for (CreditCardStatement statement :
                statementRepository.findByUserIdAndAccountIdOrderByReferenceMonthDesc(
                        userId, accountId)) {
            persistedByMonth.put(YearMonth.parse(statement.getReferenceMonth()), statement);
        }

        int horizon = Math.max(0, Math.min(futureMonths, 24));
        Map<YearMonth, List<ProjectedInstallmentResponse>> futureProjections =
                horizon > 0
                        ? projectionService.projectFutureByMonth(
                                userId, card, currentMonth, horizon)
                        : Map.of();

        Set<YearMonth> monthsToInclude = new LinkedHashSet<>(persistedByMonth.keySet());
        monthsToInclude.add(currentMonth);
        for (Map.Entry<YearMonth, List<ProjectedInstallmentResponse>> entry :
                futureProjections.entrySet()) {
            if (!entry.getValue().isEmpty()) {
                monthsToInclude.add(entry.getKey());
            }
        }
        for (int i = 1; i <= Math.min(horizon, 3); i++) {
            monthsToInclude.add(currentMonth.plusMonths(i));
        }

        List<YearMonth> sortedMonths =
                monthsToInclude.stream().sorted(Comparator.reverseOrder()).toList();

        List<CreditCardStatementSummaryResponse> summaries = new ArrayList<>(sortedMonths.size());
        for (YearMonth month : sortedMonths) {
            CreditCardStatement persisted = persistedByMonth.get(month);
            List<ProjectedInstallmentResponse> projected =
                    futureProjections.containsKey(month)
                            ? futureProjections.get(month)
                            : projectionService.projectForMonth(userId, card, month);
            summaries.add(
                    buildSummary(userId, card, month, persisted, projected, today, currentMonth));
        }
        return summaries;
    }

    @Override
    @Transactional(readOnly = true)
    public CreditCardStatementDetailResponse getStatementDetail(
            Long userId, Long accountId, String referenceMonth) {
        Account card = requireCreditCardAccount(userId, accountId);
        YearMonth ym = parseReferenceMonth(referenceMonth);
        LocalDate today = ReportingClock.today();
        YearMonth currentMonth =
                CreditCardCycleCalculator.referenceMonthForDate(
                        today, card.getStatementClosingDay(), card.getStatementDueDay());

        CreditCardStatement persisted =
                statementRepository
                        .findByUserIdAndAccountIdAndReferenceMonth(userId, accountId, ym.toString())
                        .orElse(null);

        List<Transaction> cycleTransactions = loadCycleTransactions(userId, card, ym, persisted);
        List<ProjectedInstallmentResponse> projected =
                projectionService.projectForMonth(userId, card, ym);
        List<CreditCardStatementPayment> payments =
                persisted != null
                        ? paymentRepository.findByStatementIdOrderByCreatedAtAsc(persisted.getId())
                        : List.of();

        CreditCardStatementSummaryResponse summary =
                buildSummary(
                        userId,
                        card,
                        ym,
                        persisted,
                        cycleTransactions,
                        projected,
                        payments,
                        today,
                        currentMonth);

        List<TransactionResponse> txResponses = mapTransactions(userId, card, cycleTransactions);
        List<CreditCardStatementPaymentResponse> paymentResponses = mapPayments(userId, payments);

        return CreditCardStatementDetailResponse.builder()
                .summary(summary)
                .transactions(txResponses)
                .projectedInstallments(projected)
                .payments(paymentResponses)
                .build();
    }

    @Override
    public CreditCardStatementDetailResponse ensureStatement(
            Long userId, Long accountId, String referenceMonth) {
        Account card = requireCreditCardAccount(userId, accountId);
        YearMonth ym = parseReferenceMonth(referenceMonth);
        upsertStatementFromImport(userId, card, ym, null, null, null, null, null);
        return getStatementDetail(userId, accountId, ym.toString());
    }

    @Override
    public CreditCardStatementDetailResponse closeStatement(Long userId, Long statementId) {
        CreditCardStatement statement = requireStatement(userId, statementId);
        Account card = requireCreditCardAccount(userId, statement.getAccountId());
        if (statement.getStatus() == CreditCardStatementStatus.OPEN) {
            statement.setStatus(CreditCardStatementStatus.CLOSED);
            statement.setClosedAt(LocalDateTime.now());
            recalculateAndSaveStatus(userId, card, statement);
        }
        return getStatementDetail(userId, card.getId(), statement.getReferenceMonth());
    }

    @Override
    public CreditCardStatementDetailResponse reopenStatement(Long userId, Long statementId) {
        CreditCardStatement statement = requireStatement(userId, statementId);
        Account card = requireCreditCardAccount(userId, statement.getAccountId());
        statement.setStatus(CreditCardStatementStatus.OPEN);
        statement.setClosedAt(null);
        statementRepository.save(statement);
        return getStatementDetail(userId, card.getId(), statement.getReferenceMonth());
    }

    @Override
    public CreditCardStatementDetailResponse payStatement(
            Long userId, Long statementId, PayCreditCardStatementRequest request) {
        CreditCardStatement statement = requireStatement(userId, statementId);
        Account card = requireCreditCardAccount(userId, statement.getAccountId());
        Account sourceAccount =
                accountRepository
                        .findByIdAndUserId(request.getSourceAccountId(), userId)
                        .orElseThrow(
                                () ->
                                        AccountNotFoundException.byIdAndUser(
                                                request.getSourceAccountId(), userId));
        if (sourceAccount.getId().equals(card.getId())) {
            throw new InvalidTransactionException(
                    "Source account must be different from the credit card account");
        }

        String description =
                request.getNotes() != null && !request.getNotes().isBlank()
                        ? request.getNotes().trim()
                        : "Pagamento fatura "
                                + card.getName()
                                + " ("
                                + statement.getReferenceMonth()
                                + ")";

        TransactionRequest transferRequest =
                TransactionRequest.builder()
                        .accountId(sourceAccount.getId())
                        .toAccountId(card.getId())
                        .type(TransactionType.TRANSFER)
                        .amount(request.getAmount())
                        .currency(card.getCurrency())
                        .date(request.getPaymentDate())
                        .description(description)
                        .notes(request.getNotes())
                        .build();

        TransactionResponse createdTransfer =
                transactionService.createTransfer(userId, transferRequest);

        Long linkedTxId = resolveDestinationLegId(userId, card.getId(), createdTransfer);

        CreditCardStatementPayment payment =
                CreditCardStatementPayment.builder()
                        .userId(userId)
                        .statementId(statement.getId())
                        .transactionId(linkedTxId)
                        .amountApplied(request.getAmount())
                        .build();
        paymentRepository.save(payment);

        recalculateAndSaveStatus(userId, card, statement);
        return getStatementDetail(userId, card.getId(), statement.getReferenceMonth());
    }

    @Override
    public CreditCardStatementDetailResponse linkPayment(
            Long userId, Long statementId, LinkStatementPaymentRequest request) {
        CreditCardStatement statement = requireStatement(userId, statementId);
        Account card = requireCreditCardAccount(userId, statement.getAccountId());

        Transaction tx =
                transactionRepository
                        .findByIdAndUserId(request.getTransactionId(), userId)
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Transaction not found: "
                                                        + request.getTransactionId()));
        if (Boolean.TRUE.equals(tx.getIsDeleted())) {
            throw new InvalidTransactionException("Cannot link a deleted transaction as payment");
        }
        boolean isCardCredit =
                card.getId().equals(tx.getAccountId()) && tx.getType() == TransactionType.INCOME;
        boolean isTransferToCard = card.getId().equals(tx.getToAccountId());
        if (!isCardCredit && !isTransferToCard) {
            throw new InvalidTransactionException(
                    "Selected transaction must be a credit or transfer to this credit card");
        }
        if (paymentRepository.existsByStatementIdAndTransactionId(statement.getId(), tx.getId())) {
            throw new InvalidTransactionException(
                    "Transaction is already linked to this statement");
        }

        CreditCardStatementPayment payment =
                CreditCardStatementPayment.builder()
                        .userId(userId)
                        .statementId(statement.getId())
                        .transactionId(tx.getId())
                        .amountApplied(request.getAmountApplied())
                        .build();
        paymentRepository.save(payment);

        recalculateAndSaveStatus(userId, card, statement);
        return getStatementDetail(userId, card.getId(), statement.getReferenceMonth());
    }

    @Override
    public CreditCardStatementDetailResponse unlinkPayment(
            Long userId, Long statementId, Long paymentId) {
        CreditCardStatement statement = requireStatement(userId, statementId);
        Account card = requireCreditCardAccount(userId, statement.getAccountId());
        CreditCardStatementPayment payment =
                paymentRepository
                        .findByIdAndUserId(paymentId, userId)
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Statement payment not found: " + paymentId));
        if (!statement.getId().equals(payment.getStatementId())) {
            throw new InvalidTransactionException(
                    "Payment does not belong to the specified statement");
        }
        paymentRepository.delete(payment);
        recalculateAndSaveStatus(userId, card, statement);
        return getStatementDetail(userId, card.getId(), statement.getReferenceMonth());
    }

    @Override
    @Transactional(readOnly = true)
    public List<TransactionResponse> findCandidatePayments(Long userId, Long statementId) {
        CreditCardStatement statement = requireStatement(userId, statementId);
        Account card = requireCreditCardAccount(userId, statement.getAccountId());
        LocalDate fromDate = statement.getClosingDate().minusDays(15);
        LocalDate toDate = statement.getDueDate().plusDays(45);

        Set<Long> alreadyLinked = new LinkedHashSet<>();
        for (CreditCardStatementPayment payment :
                paymentRepository.findByStatementIdOrderByCreatedAtAsc(statement.getId())) {
            alreadyLinked.add(payment.getTransactionId());
        }

        List<Transaction> credits =
                transactionRepository.findCardCreditsInWindow(
                        userId, card.getId(), fromDate, toDate);
        List<Transaction> unlinked =
                credits.stream().filter(t -> !alreadyLinked.contains(t.getId())).toList();
        return mapTransactions(userId, card, unlinked);
    }

    @Override
    @Transactional(readOnly = true)
    public List<InstallmentCommitmentMonthResponse> getMonthlyCommitments(
            Long userId, Long accountId, int monthsAhead) {
        Account card = requireCreditCardAccount(userId, accountId);
        LocalDate today = ReportingClock.today();
        YearMonth currentMonth =
                CreditCardCycleCalculator.referenceMonthForDate(
                        today, card.getStatementClosingDay(), card.getStatementDueDay());
        return projectionService.getMonthlyCommitments(
                userId, card, currentMonth.plusMonths(1), monthsAhead);
    }

    @Override
    public CreditCardStatement upsertStatementFromImport(
            Long userId,
            Account cardAccount,
            YearMonth referenceMonth,
            LocalDate closingDate,
            LocalDate dueDate,
            BigDecimal declaredTotal,
            Boolean openStatement,
            Long importSessionId) {
        CreditCardCycleCalculator.CycleBounds bounds =
                CreditCardCycleCalculator.cycleForMonth(
                        referenceMonth,
                        cardAccount.getStatementClosingDay(),
                        cardAccount.getStatementDueDay());
        CreditCardStatement statement =
                statementRepository
                        .findByUserIdAndAccountIdAndReferenceMonth(
                                userId, cardAccount.getId(), referenceMonth.toString())
                        .orElseGet(
                                () ->
                                        CreditCardStatement.builder()
                                                .userId(userId)
                                                .accountId(cardAccount.getId())
                                                .referenceMonth(referenceMonth.toString())
                                                .periodStart(bounds.periodStart())
                                                .periodEnd(
                                                        closingDate != null
                                                                ? closingDate
                                                                : bounds.periodEnd())
                                                .closingDate(
                                                        closingDate != null
                                                                ? closingDate
                                                                : bounds.closingDate())
                                                .dueDate(
                                                        dueDate != null
                                                                ? dueDate
                                                                : bounds.dueDate())
                                                .status(CreditCardStatementStatus.OPEN)
                                                .build());

        if (closingDate != null) {
            statement.setClosingDate(closingDate);
            statement.setPeriodEnd(closingDate);
        }
        if (dueDate != null) {
            statement.setDueDate(dueDate);
        }
        if (declaredTotal != null) {
            statement.setDeclaredTotal(declaredTotal.abs());
        }
        if (importSessionId != null) {
            statement.setImportSessionId(importSessionId);
        }
        if (Boolean.FALSE.equals(openStatement)
                && statement.getStatus() == CreditCardStatementStatus.OPEN) {
            statement.setStatus(CreditCardStatementStatus.CLOSED);
            statement.setClosedAt(LocalDateTime.now());
        } else if (Boolean.TRUE.equals(openStatement)
                && statement.getStatus() == CreditCardStatementStatus.CLOSED) {
            statement.setStatus(CreditCardStatementStatus.OPEN);
            statement.setClosedAt(null);
        }

        return statementRepository.save(statement);
    }

    private CreditCardOverviewResponse buildCardOverview(Long userId, Account card) {
        LocalDate today = ReportingClock.today();
        YearMonth currentMonth =
                CreditCardCycleCalculator.referenceMonthForDate(
                        today, card.getStatementClosingDay(), card.getStatementDueDay());

        CreditCardStatement currentPersisted =
                statementRepository
                        .findByUserIdAndAccountIdAndReferenceMonth(
                                userId, card.getId(), currentMonth.toString())
                        .orElse(null);

        List<ProjectedInstallmentResponse> currentProjected =
                projectionService.projectForMonth(userId, card, currentMonth);
        CreditCardStatementSummaryResponse currentSummary =
                buildSummary(
                        userId,
                        card,
                        currentMonth,
                        currentPersisted,
                        currentProjected,
                        today,
                        currentMonth);

        BigDecimal currentBalance = card.getBalance() != null ? card.getBalance() : BigDecimal.ZERO;
        BigDecimal currentDebt =
                currentBalance.signum() < 0 ? currentBalance.negate() : BigDecimal.ZERO;
        BigDecimal committedFuture =
                projectionService.calculateCommittedFutureInstallments(userId, card, currentMonth);
        BigDecimal usedLimit = currentDebt.add(committedFuture);

        BigDecimal creditLimit = card.getCreditLimit();
        BigDecimal availableLimit = null;
        BigDecimal utilizationPercent = null;
        if (creditLimit != null) {
            availableLimit = creditLimit.subtract(usedLimit).max(BigDecimal.ZERO);
            if (creditLimit.signum() > 0) {
                utilizationPercent =
                        usedLimit
                                .multiply(ONE_HUNDRED)
                                .divide(creditLimit, 2, RoundingMode.HALF_UP)
                                .min(ONE_HUNDRED);
            } else {
                utilizationPercent = BigDecimal.ZERO;
            }
        }

        LocalDate bestPurchaseDate =
                CreditCardCycleCalculator.bestPurchaseDate(
                        today, card.getStatementClosingDay(), card.getStatementDueDay());

        return CreditCardOverviewResponse.builder()
                .accountId(card.getId())
                .accountName(card.getName())
                .accountNumber(card.getAccountNumber())
                .currency(card.getCurrency())
                .institutionName(
                        card.getInstitution() != null ? card.getInstitution().getName() : null)
                .currentBalance(currentBalance)
                .creditLimit(creditLimit)
                .currentDebt(currentDebt)
                .committedFutureInstallments(committedFuture)
                .usedLimit(usedLimit)
                .availableLimit(availableLimit)
                .utilizationPercent(utilizationPercent)
                .statementClosingDay(card.getStatementClosingDay())
                .statementDueDay(card.getStatementDueDay())
                .bestPurchaseDate(bestPurchaseDate)
                .currentStatement(currentSummary)
                .build();
    }

    private CreditCardStatementSummaryResponse buildSummary(
            Long userId,
            Account card,
            YearMonth month,
            CreditCardStatement persisted,
            List<ProjectedInstallmentResponse> projected,
            LocalDate today,
            YearMonth currentMonth) {
        List<Transaction> cycleTxs = loadCycleTransactions(userId, card, month, persisted);
        List<CreditCardStatementPayment> payments =
                persisted != null
                        ? paymentRepository.findByStatementIdOrderByCreatedAtAsc(persisted.getId())
                        : List.of();
        return buildSummary(
                userId, card, month, persisted, cycleTxs, projected, payments, today, currentMonth);
    }

    private CreditCardStatementSummaryResponse buildSummary(
            Long userId,
            Account card,
            YearMonth month,
            CreditCardStatement persisted,
            List<Transaction> cycleTxs,
            List<ProjectedInstallmentResponse> projected,
            List<CreditCardStatementPayment> payments,
            LocalDate today,
            YearMonth currentMonth) {
        CreditCardCycleCalculator.CycleBounds bounds =
                CreditCardCycleCalculator.cycleForMonth(
                        month, card.getStatementClosingDay(), card.getStatementDueDay());

        LocalDate periodStart =
                persisted != null ? persisted.getPeriodStart() : bounds.periodStart();
        LocalDate periodEnd = persisted != null ? persisted.getPeriodEnd() : bounds.periodEnd();
        LocalDate closingDate =
                persisted != null ? persisted.getClosingDate() : bounds.closingDate();
        LocalDate dueDate = persisted != null ? persisted.getDueDate() : bounds.dueDate();

        Set<Long> linkedPaymentTxIds = new LinkedHashSet<>();
        for (CreditCardStatementPayment payment : payments) {
            linkedPaymentTxIds.add(payment.getTransactionId());
        }

        BigDecimal purchases = BigDecimal.ZERO;
        BigDecimal credits = BigDecimal.ZERO;
        for (Transaction tx : cycleTxs) {
            BigDecimal amount =
                    tx.getBalanceAmount() != null ? tx.getBalanceAmount() : BigDecimal.ZERO;
            if (tx.getType() == TransactionType.EXPENSE) {
                purchases = purchases.add(amount);
            } else if (tx.getType() == TransactionType.INCOME) {
                // Exclude linked bill-payment transfers/credits from purchase credits so they count
                // as payments rather than lowering the billed amount.
                if (tx.getTransferId() == null && !linkedPaymentTxIds.contains(tx.getId())) {
                    credits = credits.add(amount);
                }
            }
        }

        BigDecimal calculatedTotal = purchases.subtract(credits).max(BigDecimal.ZERO);
        BigDecimal statementTotal =
                persisted != null && persisted.getDeclaredTotal() != null
                        ? persisted.getDeclaredTotal()
                        : calculatedTotal;

        BigDecimal paidAmount =
                payments.stream()
                        .map(CreditCardStatementPayment::getAmountApplied)
                        .filter(Objects::nonNull)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal remaining = statementTotal.subtract(paidAmount).max(BigDecimal.ZERO);

        BigDecimal projectedInstallmentsTotal =
                projected.stream()
                        .map(ProjectedInstallmentResponse::getAmount)
                        .filter(Objects::nonNull)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal projectedTotal = statementTotal.add(projectedInstallmentsTotal);

        CreditCardStatementStatus effectiveStatus =
                computeEffectiveStatus(
                        persisted, closingDate, dueDate, statementTotal, paidAmount, today);

        return CreditCardStatementSummaryResponse.builder()
                .id(persisted != null ? persisted.getId() : null)
                .accountId(card.getId())
                .referenceMonth(month.toString())
                .periodStart(periodStart)
                .periodEnd(periodEnd)
                .closingDate(closingDate)
                .dueDate(dueDate)
                .status(effectiveStatus)
                .purchasesTotal(purchases)
                .creditsTotal(credits)
                .statementTotal(statementTotal)
                .declaredTotal(persisted != null ? persisted.getDeclaredTotal() : null)
                .paidAmount(paidAmount)
                .remainingAmount(remaining)
                .projectedInstallmentsTotal(projectedInstallmentsTotal)
                .projectedTotal(projectedTotal)
                .transactionCount(cycleTxs.size())
                .projectedInstallmentCount(projected.size())
                .futureCycle(month.isAfter(currentMonth))
                .build();
    }

    private CreditCardStatementStatus computeEffectiveStatus(
            CreditCardStatement persisted,
            LocalDate closingDate,
            LocalDate dueDate,
            BigDecimal statementTotal,
            BigDecimal paidAmount,
            LocalDate today) {
        if (statementTotal.signum() > 0 && paidAmount.compareTo(statementTotal) >= 0) {
            return CreditCardStatementStatus.PAID;
        }
        if (paidAmount.signum() > 0) {
            return CreditCardStatementStatus.PARTIALLY_PAID;
        }
        boolean closed =
                (persisted != null && persisted.getStatus() != CreditCardStatementStatus.OPEN)
                        || today.isAfter(closingDate);
        if (!closed) {
            return CreditCardStatementStatus.OPEN;
        }
        if (statementTotal.signum() > 0 && today.isAfter(dueDate)) {
            return CreditCardStatementStatus.OVERDUE;
        }
        return CreditCardStatementStatus.CLOSED;
    }

    private void recalculateAndSaveStatus(
            Long userId, Account card, CreditCardStatement statement) {
        YearMonth ym = YearMonth.parse(statement.getReferenceMonth());
        LocalDate today = ReportingClock.today();
        List<Transaction> cycleTxs = loadCycleTransactions(userId, card, ym, statement);
        List<CreditCardStatementPayment> payments =
                paymentRepository.findByStatementIdOrderByCreatedAtAsc(statement.getId());
        CreditCardStatementSummaryResponse summary =
                buildSummary(userId, card, ym, statement, cycleTxs, List.of(), payments, today, ym);
        statement.setStatus(summary.getStatus());
        statementRepository.save(statement);
    }

    private List<Transaction> loadCycleTransactions(
            Long userId, Account card, YearMonth month, CreditCardStatement persisted) {
        CreditCardCycleCalculator.CycleBounds bounds =
                CreditCardCycleCalculator.cycleForMonth(
                        month, card.getStatementClosingDay(), card.getStatementDueDay());
        LocalDate start = persisted != null ? persisted.getPeriodStart() : bounds.periodStart();
        LocalDate end = persisted != null ? persisted.getPeriodEnd() : bounds.periodEnd();

        Map<Long, Transaction> byId = new LinkedHashMap<>();
        if (persisted != null) {
            for (Transaction tx :
                    transactionRepository
                            .findByUserIdAndStatementIdAndIsDeletedFalseOrderByDateDescIdDesc(
                                    userId, persisted.getId())) {
                byId.put(tx.getId(), tx);
            }
        }
        for (Transaction tx :
                transactionRepository.findUnassignedForAccountInPeriod(
                        userId, card.getId(), start, end)) {
            byId.putIfAbsent(tx.getId(), tx);
        }
        return byId.values().stream()
                .sorted(
                        Comparator.comparing(Transaction::getDate)
                                .reversed()
                                .thenComparing(Transaction::getId, Comparator.reverseOrder()))
                .toList();
    }

    private List<TransactionResponse> mapTransactions(
            Long userId, Account card, List<Transaction> transactions) {
        if (transactions.isEmpty()) {
            return List.of();
        }
        Map<Long, Category> categoriesById = new HashMap<>();
        for (Category category : categoryRepository.findByUserId(userId)) {
            categoriesById.put(category.getId(), category);
        }
        List<TransactionResponse> result = new ArrayList<>(transactions.size());
        for (Transaction tx : transactions) {
            TransactionResponse response = transactionMapper.toResponse(tx);
            response.setAccountName(card.getName());
            if (tx.getCategoryId() != null) {
                Category category = categoriesById.get(tx.getCategoryId());
                if (category != null) {
                    response.setCategoryName(category.getName());
                    response.setCategoryIcon(category.getIcon());
                    response.setCategoryColor(category.getColor());
                }
            }
            result.add(response);
        }
        return result;
    }

    private List<CreditCardStatementPaymentResponse> mapPayments(
            Long userId, List<CreditCardStatementPayment> payments) {
        if (payments.isEmpty()) {
            return List.of();
        }
        Map<Long, Account> accountsById = new HashMap<>();
        for (Account account : accountRepository.findByUserId(userId)) {
            accountsById.put(account.getId(), account);
        }
        List<CreditCardStatementPaymentResponse> result = new ArrayList<>(payments.size());
        for (CreditCardStatementPayment payment : payments) {
            Transaction tx =
                    transactionRepository
                            .findByIdAndUserId(payment.getTransactionId(), userId)
                            .orElse(null);
            String sourceAccountName = null;
            if (tx != null) {
                if (tx.getToAccountId() != null && accountsById.containsKey(tx.getAccountId())) {
                    sourceAccountName = accountsById.get(tx.getAccountId()).getName();
                } else if (tx.getTransferId() != null) {
                    List<Transaction> pair =
                            transactionRepository.findByUserIdAndTransferId(
                                    userId, tx.getTransferId());
                    for (Transaction leg : pair) {
                        if (!leg.getId().equals(tx.getId())
                                && accountsById.containsKey(leg.getAccountId())) {
                            sourceAccountName = accountsById.get(leg.getAccountId()).getName();
                            break;
                        }
                    }
                }
            }
            result.add(
                    CreditCardStatementPaymentResponse.builder()
                            .id(payment.getId())
                            .statementId(payment.getStatementId())
                            .transactionId(payment.getTransactionId())
                            .amountApplied(payment.getAmountApplied())
                            .paymentDate(tx != null ? tx.getDate() : null)
                            .description(tx != null ? tx.getDescription() : null)
                            .sourceAccountName(sourceAccountName)
                            .createdAt(payment.getCreatedAt())
                            .build());
        }
        return result;
    }

    private Long resolveDestinationLegId(
            Long userId, Long cardAccountId, TransactionResponse createdTransfer) {
        if (createdTransfer.getTransferId() != null) {
            List<Transaction> legs =
                    transactionRepository.findByUserIdAndTransferId(
                            userId, createdTransfer.getTransferId());
            for (Transaction leg : legs) {
                if (cardAccountId.equals(leg.getAccountId())) {
                    return leg.getId();
                }
            }
        }
        return createdTransfer.getId();
    }

    private Account requireCreditCardAccount(Long userId, Long accountId) {
        Account account =
                accountRepository
                        .findByIdAndUserId(accountId, userId)
                        .orElseThrow(() -> AccountNotFoundException.byIdAndUser(accountId, userId));
        if (account.getType() != AccountType.CREDIT_CARD) {
            throw new InvalidTransactionException(
                    "Account is not a credit card account: " + accountId);
        }
        return account;
    }

    private CreditCardStatement requireStatement(Long userId, Long statementId) {
        return statementRepository
                .findByIdAndUserId(statementId, userId)
                .orElseThrow(
                        () ->
                                new ResourceNotFoundException(
                                        "Credit card statement not found: " + statementId));
    }

    private YearMonth parseReferenceMonth(String referenceMonth) {
        try {
            return YearMonth.parse(referenceMonth);
        } catch (Exception ex) {
            throw new InvalidTransactionException(
                    "Invalid statement referenceMonth (expected YYYY-MM): " + referenceMonth);
        }
    }
}
