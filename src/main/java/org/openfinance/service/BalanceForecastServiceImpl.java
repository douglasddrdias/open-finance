package org.openfinance.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.openfinance.dto.BalanceForecastAccountSummary;
import org.openfinance.dto.BalanceForecastEvent;
import org.openfinance.dto.BalanceForecastPoint;
import org.openfinance.dto.BalanceForecastResponse;
import org.openfinance.dto.BalanceForecastSourceType;
import org.openfinance.dto.CreditCardStatementSummaryResponse;
import org.openfinance.entity.Account;
import org.openfinance.entity.AccountType;
import org.openfinance.entity.RecurringTransaction;
import org.openfinance.entity.TransactionType;
import org.openfinance.exception.AccountNotFoundException;
import org.openfinance.repository.AccountRepository;
import org.openfinance.repository.RecurringTransactionRepository;
import org.openfinance.util.ReportingClock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
@Slf4j
public class BalanceForecastServiceImpl implements BalanceForecastService {

    private static final int MIN_DAYS = 7;
    private static final int MAX_DAYS = 365;
    private static final int MAX_OCCURRENCE_STEPS = 400;
    private static final int MAX_CREDIT_CARD_FUTURE_MONTHS = 24;
    private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");
    private static final Set<AccountType> CASH_ACCOUNT_TYPES =
            EnumSet.of(
                    AccountType.CHECKING, AccountType.SAVINGS, AccountType.CASH, AccountType.OTHER);

    private final AccountRepository accountRepository;
    private final RecurringTransactionRepository recurringTransactionRepository;
    private final CreditCardStatementService creditCardStatementService;
    private final DefaultCurrencyProvider defaultCurrencyProvider;
    private final CurrencyConversionHelper currencyConversionHelper;
    private final ExchangeRateService exchangeRateService;

    @Override
    public BalanceForecastResponse getBalanceForecast(
            Long userId, int days, Long accountId, boolean includeCreditCards) {
        int clampedDays = Math.max(MIN_DAYS, Math.min(days, MAX_DAYS));
        LocalDate startDate = ReportingClock.today();
        LocalDate endDate = startDate.plusDays(clampedDays);
        String baseCurrency = defaultCurrencyProvider.resolveForUser(userId);
        boolean creditCardsApplied = includeCreditCards && accountId == null;

        List<Account> activeAccounts = accountRepository.findByUserIdAndIsActive(userId, true);
        Map<Long, Account> activeAccountsById =
                activeAccounts.stream()
                        .collect(
                                Collectors.toMap(Account::getId, Function.identity(), (a, b) -> a));

        List<Account> scopedAccounts = resolveScopedAccounts(userId, accountId, activeAccounts);
        String responseCurrency =
                accountId != null
                        ? resolveCurrency(scopedAccounts.get(0).getCurrency(), baseCurrency)
                        : baseCurrency;

        Set<Long> scopeAccountIds =
                scopedAccounts.stream().map(Account::getId).collect(Collectors.toSet());

        List<BalanceForecastAccountSummary> includedSummaries = new ArrayList<>();
        BigDecimal startingBalance =
                buildAccountSummariesAndStartingBalance(
                        userId,
                        scopedAccounts,
                        responseCurrency,
                        baseCurrency,
                        startDate,
                        includedSummaries);

        List<BalanceForecastEvent> events = new ArrayList<>();
        Map<Long, Map<YearMonth, BigDecimal>> recurringCardCharges = new HashMap<>();
        Map<Long, Map<YearMonth, BigDecimal>> recurringCardChargesInResponseCurrency =
                new HashMap<>();

        collectRecurringEvents(
                userId,
                startDate,
                endDate,
                responseCurrency,
                baseCurrency,
                creditCardsApplied,
                activeAccountsById,
                scopeAccountIds,
                events,
                recurringCardCharges,
                recurringCardChargesInResponseCurrency);

        if (creditCardsApplied) {
            collectCreditCardStatementEvents(
                    userId,
                    clampedDays,
                    startDate,
                    endDate,
                    responseCurrency,
                    baseCurrency,
                    activeAccounts,
                    recurringCardCharges,
                    recurringCardChargesInResponseCurrency,
                    events);
        }

        events.sort(
                Comparator.comparing(BalanceForecastEvent::getDate)
                        .thenComparing(e -> e.getSourceType().ordinal())
                        .thenComparing(
                                BalanceForecastEvent::getTitle,
                                Comparator.nullsLast(String::compareToIgnoreCase)));

        ForecastSeries series = buildDailySeries(startDate, endDate, startingBalance, events);

        BigDecimal endingBalance = series.endingBalance();
        BigDecimal netChange = endingBalance.subtract(startingBalance);
        BigDecimal netChangePercentage =
                startingBalance.compareTo(BigDecimal.ZERO) == 0
                        ? BigDecimal.ZERO
                        : netChange
                                .multiply(ONE_HUNDRED)
                                .divide(startingBalance.abs(), 2, RoundingMode.HALF_UP);

        return BalanceForecastResponse.builder()
                .currency(responseCurrency)
                .baseCurrency(baseCurrency)
                .startDate(startDate)
                .endDate(endDate)
                .days(clampedDays)
                .accountId(accountId)
                .includeCreditCards(includeCreditCards)
                .creditCardsApplied(creditCardsApplied)
                .startingBalance(startingBalance)
                .endingBalance(endingBalance)
                .netChange(netChange)
                .netChangePercentage(netChangePercentage)
                .lowestBalance(series.lowestBalance())
                .lowestBalanceDate(series.lowestBalanceDate())
                .totalInflows(series.totalInflows())
                .totalOutflows(series.totalOutflows())
                .totalCreditCardOutflows(series.totalCreditCardOutflows())
                .hasNegativeBalance(series.lowestBalance().compareTo(BigDecimal.ZERO) < 0)
                .includedAccounts(includedSummaries)
                .points(series.points())
                .events(events)
                .build();
    }

    private List<Account> resolveScopedAccounts(
            Long userId, Long accountId, List<Account> activeAccounts) {
        if (accountId != null) {
            Account account =
                    accountRepository
                            .findByIdAndUserId(accountId, userId)
                            .orElseThrow(
                                    () -> AccountNotFoundException.byIdAndUser(accountId, userId));
            return List.of(account);
        }
        return activeAccounts.stream()
                .filter(account -> CASH_ACCOUNT_TYPES.contains(account.getType()))
                .sorted(
                        Comparator.comparing(
                                Account::getName,
                                Comparator.nullsLast(String::compareToIgnoreCase)))
                .toList();
    }

    private BigDecimal buildAccountSummariesAndStartingBalance(
            Long userId,
            List<Account> scopedAccounts,
            String responseCurrency,
            String baseCurrency,
            LocalDate startDate,
            List<BalanceForecastAccountSummary> includedSummaries) {
        BigDecimal startingBalance = BigDecimal.ZERO;
        for (Account account : scopedAccounts) {
            BigDecimal current = safeAmount(account.getBalance());
            String accountCurrency = resolveCurrency(account.getCurrency(), baseCurrency);
            BigDecimal currentInBase =
                    convertAmount(
                            userId,
                            current,
                            accountCurrency,
                            responseCurrency,
                            baseCurrency,
                            startDate);
            includedSummaries.add(
                    BalanceForecastAccountSummary.builder()
                            .id(account.getId())
                            .name(account.getName())
                            .type(account.getType())
                            .currency(accountCurrency)
                            .currentBalance(current)
                            .currentBalanceInBaseCurrency(currentInBase)
                            .build());
            startingBalance = startingBalance.add(currentInBase);
        }
        return startingBalance;
    }

    private void collectRecurringEvents(
            Long userId,
            LocalDate startDate,
            LocalDate endDate,
            String responseCurrency,
            String baseCurrency,
            boolean creditCardsApplied,
            Map<Long, Account> activeAccountsById,
            Set<Long> scopeAccountIds,
            List<BalanceForecastEvent> events,
            Map<Long, Map<YearMonth, BigDecimal>> recurringCardCharges,
            Map<Long, Map<YearMonth, BigDecimal>> recurringCardChargesInResponseCurrency) {
        List<RecurringTransaction> activeRecurring =
                recurringTransactionRepository.findByUserIdAndIsActive(userId);
        for (RecurringTransaction recurring : activeRecurring) {
            if (recurring.getNextOccurrence() == null || recurring.getAmount() == null) {
                continue;
            }
            Account sourceAccount = activeAccountsById.get(recurring.getAccountId());
            if (sourceAccount == null) {
                continue;
            }
            List<LocalDate> occurrences = expandOccurrences(recurring, startDate, endDate);
            if (occurrences.isEmpty()) {
                continue;
            }
            String nativeCurrency =
                    resolveCurrency(recurring.getCurrency(), sourceAccount.getCurrency());
            if (nativeCurrency == null) {
                nativeCurrency = baseCurrency;
            }
            BigDecimal rawAmount = recurring.getAmount().abs();
            String title = resolveRecurringTitle(recurring);

            for (LocalDate occDate : occurrences) {
                handleRecurringOccurrence(
                        userId,
                        recurring,
                        occDate,
                        rawAmount,
                        nativeCurrency,
                        title,
                        sourceAccount,
                        responseCurrency,
                        baseCurrency,
                        creditCardsApplied,
                        activeAccountsById,
                        scopeAccountIds,
                        events,
                        recurringCardCharges,
                        recurringCardChargesInResponseCurrency);
            }
        }
    }

    private void handleRecurringOccurrence(
            Long userId,
            RecurringTransaction recurring,
            LocalDate occDate,
            BigDecimal rawAmount,
            String nativeCurrency,
            String title,
            Account sourceAccount,
            String responseCurrency,
            String baseCurrency,
            boolean creditCardsApplied,
            Map<Long, Account> activeAccountsById,
            Set<Long> scopeAccountIds,
            List<BalanceForecastEvent> events,
            Map<Long, Map<YearMonth, BigDecimal>> recurringCardCharges,
            Map<Long, Map<YearMonth, BigDecimal>> recurringCardChargesInResponseCurrency) {
        TransactionType type = recurring.getType();
        if (type == TransactionType.EXPENSE && sourceAccount.getType() == AccountType.CREDIT_CARD) {
            if (!creditCardsApplied) {
                return;
            }
            YearMonth cycleMonth =
                    CreditCardCycleCalculator.referenceMonthForDate(
                            occDate,
                            sourceAccount.getStatementClosingDay(),
                            sourceAccount.getStatementDueDay());
            String cardCurrency = resolveCurrency(sourceAccount.getCurrency(), baseCurrency);
            BigDecimal inCardCurrency =
                    convertAmount(
                            userId, rawAmount, nativeCurrency, cardCurrency, baseCurrency, occDate);
            BigDecimal inResponseCurrency =
                    convertAmount(
                            userId,
                            rawAmount,
                            nativeCurrency,
                            responseCurrency,
                            baseCurrency,
                            occDate);
            recurringCardCharges
                    .computeIfAbsent(sourceAccount.getId(), ignored -> new HashMap<>())
                    .merge(cycleMonth, inCardCurrency, BigDecimal::add);
            recurringCardChargesInResponseCurrency
                    .computeIfAbsent(sourceAccount.getId(), ignored -> new HashMap<>())
                    .merge(cycleMonth, inResponseCurrency, BigDecimal::add);
            return;
        }

        if (type == TransactionType.INCOME) {
            if (!scopeAccountIds.contains(sourceAccount.getId())) {
                return;
            }
            BigDecimal signedConverted =
                    convertAmount(
                            userId,
                            rawAmount,
                            nativeCurrency,
                            responseCurrency,
                            baseCurrency,
                            occDate);
            events.add(
                    BalanceForecastEvent.builder()
                            .date(occDate)
                            .sourceType(BalanceForecastSourceType.RECURRING_INCOME)
                            .title(title)
                            .accountId(sourceAccount.getId())
                            .accountName(sourceAccount.getName())
                            .amount(rawAmount)
                            .currency(nativeCurrency)
                            .amountInBaseCurrency(signedConverted)
                            .recurringTransactionId(recurring.getId())
                            .build());
            return;
        }

        if (type == TransactionType.EXPENSE) {
            if (!scopeAccountIds.contains(sourceAccount.getId())) {
                return;
            }
            BigDecimal signedNative = rawAmount.negate();
            BigDecimal signedConverted =
                    convertAmount(
                            userId,
                            signedNative,
                            nativeCurrency,
                            responseCurrency,
                            baseCurrency,
                            occDate);
            events.add(
                    BalanceForecastEvent.builder()
                            .date(occDate)
                            .sourceType(BalanceForecastSourceType.RECURRING_EXPENSE)
                            .title(title)
                            .accountId(sourceAccount.getId())
                            .accountName(sourceAccount.getName())
                            .amount(signedNative)
                            .currency(nativeCurrency)
                            .amountInBaseCurrency(signedConverted)
                            .recurringTransactionId(recurring.getId())
                            .build());
            return;
        }

        if (type == TransactionType.TRANSFER) {
            Long toAccountId = recurring.getToAccountId();
            Account toAccount = toAccountId != null ? activeAccountsById.get(toAccountId) : null;
            boolean fromInScope = scopeAccountIds.contains(sourceAccount.getId());
            boolean toInScope = toAccount != null && scopeAccountIds.contains(toAccount.getId());

            if (fromInScope && toInScope) {
                return;
            }
            if (fromInScope) {
                if (creditCardsApplied
                        && toAccount != null
                        && toAccount.getType() == AccountType.CREDIT_CARD) {
                    return;
                }
                BigDecimal signedNative = rawAmount.negate();
                BigDecimal signedConverted =
                        convertAmount(
                                userId,
                                signedNative,
                                nativeCurrency,
                                responseCurrency,
                                baseCurrency,
                                occDate);
                events.add(
                        BalanceForecastEvent.builder()
                                .date(occDate)
                                .sourceType(BalanceForecastSourceType.RECURRING_TRANSFER_OUT)
                                .title(title)
                                .accountId(sourceAccount.getId())
                                .accountName(sourceAccount.getName())
                                .amount(signedNative)
                                .currency(nativeCurrency)
                                .amountInBaseCurrency(signedConverted)
                                .recurringTransactionId(recurring.getId())
                                .build());
            } else if (toInScope) {
                BigDecimal signedConverted =
                        convertAmount(
                                userId,
                                rawAmount,
                                nativeCurrency,
                                responseCurrency,
                                baseCurrency,
                                occDate);
                events.add(
                        BalanceForecastEvent.builder()
                                .date(occDate)
                                .sourceType(BalanceForecastSourceType.RECURRING_TRANSFER_IN)
                                .title(title)
                                .accountId(toAccount.getId())
                                .accountName(toAccount.getName())
                                .amount(rawAmount)
                                .currency(nativeCurrency)
                                .amountInBaseCurrency(signedConverted)
                                .recurringTransactionId(recurring.getId())
                                .build());
            }
        }
    }

    private void collectCreditCardStatementEvents(
            Long userId,
            int clampedDays,
            LocalDate startDate,
            LocalDate endDate,
            String responseCurrency,
            String baseCurrency,
            List<Account> activeAccounts,
            Map<Long, Map<YearMonth, BigDecimal>> recurringCardCharges,
            Map<Long, Map<YearMonth, BigDecimal>> recurringCardChargesInResponseCurrency,
            List<BalanceForecastEvent> events) {
        int futureMonths =
                Math.min(MAX_CREDIT_CARD_FUTURE_MONTHS, (int) Math.ceil(clampedDays / 30.0) + 2);
        List<Account> creditCards =
                activeAccounts.stream()
                        .filter(account -> account.getType() == AccountType.CREDIT_CARD)
                        .toList();

        for (Account card : creditCards) {
            String cardCurrency = resolveCurrency(card.getCurrency(), baseCurrency);
            Map<YearMonth, BigDecimal> cardExtraNative =
                    recurringCardCharges.getOrDefault(card.getId(), Map.of());
            Map<YearMonth, BigDecimal> cardExtraBase =
                    recurringCardChargesInResponseCurrency.getOrDefault(card.getId(), Map.of());
            Set<YearMonth> handledMonths = new HashSet<>();

            List<CreditCardStatementSummaryResponse> statements =
                    creditCardStatementService.listStatements(userId, card.getId(), futureMonths);
            for (CreditCardStatementSummaryResponse statement : statements) {
                YearMonth ym = YearMonth.parse(statement.getReferenceMonth());
                handledMonths.add(ym);
                LocalDate dueDate = statement.getDueDate();
                if (dueDate == null || dueDate.isBefore(startDate) || dueDate.isAfter(endDate)) {
                    continue;
                }
                BigDecimal baseDue =
                        statement.isFutureCycle()
                                ? safeAmount(statement.getProjectedTotal())
                                : safeAmount(statement.getRemainingAmount());
                BigDecimal extraNative = cardExtraNative.getOrDefault(ym, BigDecimal.ZERO);
                BigDecimal extraBase = cardExtraBase.getOrDefault(ym, BigDecimal.ZERO);
                BigDecimal totalNative = baseDue.add(extraNative);
                BigDecimal totalBase =
                        convertAmount(
                                        userId,
                                        baseDue,
                                        cardCurrency,
                                        responseCurrency,
                                        baseCurrency,
                                        dueDate)
                                .add(extraBase);
                if (totalBase.compareTo(BigDecimal.ZERO) > 0) {
                    events.add(
                            buildCreditCardEvent(
                                    card,
                                    statement.getReferenceMonth(),
                                    dueDate,
                                    cardCurrency,
                                    totalNative,
                                    totalBase));
                }
            }

            for (Map.Entry<YearMonth, BigDecimal> extraEntry : cardExtraBase.entrySet()) {
                YearMonth ym = extraEntry.getKey();
                if (handledMonths.contains(ym)) {
                    continue;
                }
                LocalDate dueDate =
                        CreditCardCycleCalculator.cycleForMonth(
                                        ym,
                                        card.getStatementClosingDay(),
                                        card.getStatementDueDay())
                                .dueDate();
                if (dueDate.isBefore(startDate) || dueDate.isAfter(endDate)) {
                    continue;
                }
                BigDecimal totalBase = extraEntry.getValue();
                BigDecimal totalNative = cardExtraNative.getOrDefault(ym, BigDecimal.ZERO);
                if (totalBase.compareTo(BigDecimal.ZERO) > 0) {
                    events.add(
                            buildCreditCardEvent(
                                    card,
                                    ym.toString(),
                                    dueDate,
                                    cardCurrency,
                                    totalNative,
                                    totalBase));
                }
            }
        }
    }

    private BalanceForecastEvent buildCreditCardEvent(
            Account card,
            String referenceMonth,
            LocalDate dueDate,
            String cardCurrency,
            BigDecimal positiveNativeAmount,
            BigDecimal positiveResponseAmount) {
        return BalanceForecastEvent.builder()
                .date(dueDate)
                .sourceType(BalanceForecastSourceType.CREDIT_CARD_STATEMENT)
                .title(card.getName() + " (" + referenceMonth + ")")
                .accountId(card.getId())
                .accountName(card.getName())
                .amount(positiveNativeAmount.negate())
                .currency(cardCurrency)
                .amountInBaseCurrency(positiveResponseAmount.negate())
                .statementReferenceMonth(referenceMonth)
                .build();
    }

    private List<LocalDate> expandOccurrences(
            RecurringTransaction recurring, LocalDate startDate, LocalDate endDate) {
        LocalDate initial = recurring.getNextOccurrence();
        LocalDate recurringEnd = recurring.getEndDate();
        int anchor =
                recurring.getAnchorDay() != null
                        ? recurring.getAnchorDay()
                        : initial.getDayOfMonth();
        List<LocalDate> dates = new ArrayList<>();
        long step = 0;
        for (int iterations = 0; iterations < MAX_OCCURRENCE_STEPS; iterations++) {
            LocalDate occDate =
                    RecurringTransaction.advance(initial, recurring.getFrequency(), anchor, step);
            step++;
            if (recurringEnd != null && occDate.isAfter(recurringEnd)) {
                break;
            }
            if (occDate.isAfter(endDate)) {
                break;
            }
            if (!occDate.isBefore(startDate)) {
                dates.add(occDate);
            }
        }
        return dates;
    }

    private ForecastSeries buildDailySeries(
            LocalDate startDate,
            LocalDate endDate,
            BigDecimal startingBalance,
            List<BalanceForecastEvent> sortedEvents) {
        Map<LocalDate, List<BalanceForecastEvent>> eventsByDate =
                sortedEvents.stream().collect(Collectors.groupingBy(BalanceForecastEvent::getDate));

        BigDecimal runningBalance = startingBalance;
        BigDecimal lowestBalance = startingBalance;
        LocalDate lowestBalanceDate = startDate;
        BigDecimal totalInflows = BigDecimal.ZERO;
        BigDecimal totalOutflows = BigDecimal.ZERO;
        BigDecimal totalCreditCardOutflows = BigDecimal.ZERO;
        List<BalanceForecastPoint> points = new ArrayList<>();

        for (LocalDate day = startDate; !day.isAfter(endDate); day = day.plusDays(1)) {
            List<BalanceForecastEvent> dayEvents = eventsByDate.getOrDefault(day, List.of());
            BigDecimal dayInflow = BigDecimal.ZERO;
            BigDecimal dayOutflow = BigDecimal.ZERO;
            BigDecimal dayCcOutflow = BigDecimal.ZERO;

            for (BalanceForecastEvent event : dayEvents) {
                BigDecimal amt = safeAmount(event.getAmountInBaseCurrency());
                runningBalance = runningBalance.add(amt);
                event.setBalanceAfter(runningBalance);
                if (amt.compareTo(BigDecimal.ZERO) > 0) {
                    dayInflow = dayInflow.add(amt);
                } else if (event.getSourceType()
                        == BalanceForecastSourceType.CREDIT_CARD_STATEMENT) {
                    dayCcOutflow = dayCcOutflow.add(amt.abs());
                } else {
                    dayOutflow = dayOutflow.add(amt.abs());
                }
            }

            if (runningBalance.compareTo(lowestBalance) < 0) {
                lowestBalance = runningBalance;
                lowestBalanceDate = day;
            }
            totalInflows = totalInflows.add(dayInflow);
            totalOutflows = totalOutflows.add(dayOutflow);
            totalCreditCardOutflows = totalCreditCardOutflows.add(dayCcOutflow);

            points.add(
                    BalanceForecastPoint.builder()
                            .date(day)
                            .balance(runningBalance)
                            .inflow(dayInflow)
                            .outflow(dayOutflow)
                            .creditCardOutflow(dayCcOutflow)
                            .eventCount(dayEvents.size())
                            .build());
        }

        return new ForecastSeries(
                points,
                runningBalance,
                lowestBalance,
                lowestBalanceDate,
                totalInflows,
                totalOutflows,
                totalCreditCardOutflows);
    }

    private BigDecimal convertAmount(
            Long userId,
            BigDecimal amount,
            String fromCurrency,
            String toCurrency,
            String baseCurrency,
            LocalDate date) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) == 0) {
            return BigDecimal.ZERO;
        }
        if (fromCurrency == null
                || toCurrency == null
                || fromCurrency.equalsIgnoreCase(toCurrency)) {
            return amount;
        }
        if (toCurrency.equalsIgnoreCase(baseCurrency)) {
            return safeAmount(
                    currencyConversionHelper
                            .convert(
                                    userId,
                                    fromCurrency,
                                    amount,
                                    false,
                                    null,
                                    "balance forecast",
                                    date)
                            .amountInBaseCurrency());
        }
        try {
            return safeAmount(exchangeRateService.convert(amount, fromCurrency, toCurrency, date));
        } catch (Exception e) {
            log.warn(
                    "Currency conversion failed for balance forecast (user={}, {}->{}): {}",
                    userId,
                    fromCurrency,
                    toCurrency,
                    e.getMessage());
            return amount;
        }
    }

    private String resolveRecurringTitle(RecurringTransaction recurring) {
        if (recurring.getDescription() != null && !recurring.getDescription().isBlank()) {
            return recurring.getDescription();
        }
        if (recurring.getPayee() != null && !recurring.getPayee().isBlank()) {
            return recurring.getPayee();
        }
        return recurring.getType().name();
    }

    private String resolveCurrency(String currency, String fallback) {
        return (currency != null && !currency.isBlank()) ? currency : fallback;
    }

    private BigDecimal safeAmount(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    private record ForecastSeries(
            List<BalanceForecastPoint> points,
            BigDecimal endingBalance,
            BigDecimal lowestBalance,
            LocalDate lowestBalanceDate,
            BigDecimal totalInflows,
            BigDecimal totalOutflows,
            BigDecimal totalCreditCardOutflows) {}
}
