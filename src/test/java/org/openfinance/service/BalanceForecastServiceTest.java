package org.openfinance.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.openfinance.dto.BalanceForecastEvent;
import org.openfinance.dto.BalanceForecastResponse;
import org.openfinance.dto.BalanceForecastSourceType;
import org.openfinance.dto.CreditCardStatementSummaryResponse;
import org.openfinance.entity.Account;
import org.openfinance.entity.AccountType;
import org.openfinance.entity.CreditCardStatementStatus;
import org.openfinance.entity.RecurringFrequency;
import org.openfinance.entity.RecurringTransaction;
import org.openfinance.entity.TransactionType;
import org.openfinance.exception.AccountNotFoundException;
import org.openfinance.repository.AccountRepository;
import org.openfinance.repository.RecurringTransactionRepository;
import org.openfinance.util.ReportingClock;

@ExtendWith(MockitoExtension.class)
@DisplayName("BalanceForecastService Unit Tests")
class BalanceForecastServiceTest {

    private static final Long USER_ID = 1L;
    private static final LocalDate TODAY = LocalDate.of(2026, 1, 15);

    @Mock private AccountRepository accountRepository;
    @Mock private RecurringTransactionRepository recurringTransactionRepository;
    @Mock private CreditCardStatementService creditCardStatementService;
    @Mock private DefaultCurrencyProvider defaultCurrencyProvider;
    @Mock private CurrencyConversionHelper currencyConversionHelper;
    @Mock private ExchangeRateService exchangeRateService;

    @InjectMocks private BalanceForecastServiceImpl service;

    private ReportingClock.Scope clockScope;

    @BeforeEach
    void setUp() {
        clockScope =
                ReportingClock.use(
                        Clock.fixed(
                                TODAY.atStartOfDay(ZoneOffset.UTC).toInstant(), ZoneOffset.UTC));
        lenient().when(defaultCurrencyProvider.resolveForUser(USER_ID)).thenReturn("BRL");
        lenient()
                .when(recurringTransactionRepository.findByUserIdAndIsActive(USER_ID))
                .thenReturn(List.of());
    }

    @AfterEach
    void tearDown() {
        if (clockScope != null) {
            clockScope.close();
        }
    }

    @Test
    @DisplayName("Should consolidate only active cash accounts and convert foreign currencies")
    void shouldConsolidateCashAccountsWithCurrencyConversion() {
        Account checking = account(1L, "Checking", AccountType.CHECKING, "BRL", "1000.00");
        Account usdSavings = account(2L, "USD Savings", AccountType.SAVINGS, "USD", "200.00");
        Account cash = account(3L, "Wallet", AccountType.CASH, "BRL", "150.00");
        Account other = account(4L, "Reserve", AccountType.OTHER, "BRL", "50.00");
        Account investment = account(5L, "Brokerage", AccountType.INVESTMENT, "BRL", "9999.00");
        Account locked = account(6L, "CDB Locked", AccountType.LOCKED_SAVINGS, "BRL", "5000.00");
        Account card = account(7L, "Visa", AccountType.CREDIT_CARD, "BRL", "-800.00");

        when(accountRepository.findByUserIdAndIsActive(USER_ID, true))
                .thenReturn(List.of(checking, usdSavings, cash, other, investment, locked, card));
        when(currencyConversionHelper.convert(
                        eq(USER_ID),
                        eq("USD"),
                        eq(new BigDecimal("200.00")),
                        anyBoolean(),
                        any(),
                        anyString(),
                        eq(TODAY)))
                .thenReturn(
                        new CurrencyConversionHelper.ConversionResult(
                                "BRL",
                                new BigDecimal("1000.00"),
                                new BigDecimal("5.0"),
                                true,
                                null,
                                null,
                                null));
        when(creditCardStatementService.listStatements(eq(USER_ID), eq(7L), anyInt()))
                .thenReturn(List.of());

        BalanceForecastResponse response = service.getBalanceForecast(USER_ID, 30, null, true);

        assertThat(response.getCurrency()).isEqualTo("BRL");
        assertThat(response.getStartingBalance()).isEqualByComparingTo("2200.00");
        assertThat(response.getEndingBalance()).isEqualByComparingTo("2200.00");
        assertThat(response.getIncludedAccounts())
                .extracting(a -> a.getId())
                .containsExactlyInAnyOrder(1L, 2L, 3L, 4L);
        assertThat(response.getPoints()).hasSize(31);
        assertThat(response.isCreditCardsApplied()).isTrue();
    }

    @Test
    @DisplayName(
            "Should handle recurring income, expense, transfers, and skip card payment transfer when credit cards enabled")
    void shouldHandleRecurringTransfersAndAvoidDoubleCounting() {
        Account checking = account(1L, "Checking", AccountType.CHECKING, "BRL", "1000.00");
        Account savings = account(2L, "Savings", AccountType.SAVINGS, "BRL", "500.00");
        Account investment = account(3L, "Brokerage", AccountType.INVESTMENT, "BRL", "0.00");
        Account card = account(4L, "Visa", AccountType.CREDIT_CARD, "BRL", "0.00");
        card.setStatementClosingDay(20);
        card.setStatementDueDay(28);

        when(accountRepository.findByUserIdAndIsActive(USER_ID, true))
                .thenReturn(List.of(checking, savings, investment, card));
        when(creditCardStatementService.listStatements(eq(USER_ID), eq(4L), anyInt()))
                .thenReturn(List.of());

        RecurringTransaction salary =
                recurring(
                        10L,
                        1L,
                        null,
                        TransactionType.INCOME,
                        "3000.00",
                        "Salary",
                        RecurringFrequency.MONTHLY,
                        TODAY.plusDays(5),
                        null);
        RecurringTransaction rent =
                recurring(
                        11L,
                        1L,
                        null,
                        TransactionType.EXPENSE,
                        "1200.00",
                        "Rent",
                        RecurringFrequency.MONTHLY,
                        TODAY.plusDays(10),
                        null);
        RecurringTransaction internalTransfer =
                recurring(
                        12L,
                        1L,
                        2L,
                        TransactionType.TRANSFER,
                        "400.00",
                        "Move to savings",
                        RecurringFrequency.MONTHLY,
                        TODAY.plusDays(7),
                        null);
        RecurringTransaction investTransfer =
                recurring(
                        13L,
                        1L,
                        3L,
                        TransactionType.TRANSFER,
                        "500.00",
                        "Invest",
                        RecurringFrequency.MONTHLY,
                        TODAY.plusDays(8),
                        null);
        RecurringTransaction cardPaymentTransfer =
                recurring(
                        14L,
                        1L,
                        4L,
                        TransactionType.TRANSFER,
                        "600.00",
                        "Pay Visa",
                        RecurringFrequency.MONTHLY,
                        TODAY.plusDays(12),
                        null);

        when(recurringTransactionRepository.findByUserIdAndIsActive(USER_ID))
                .thenReturn(
                        List.of(
                                salary,
                                rent,
                                internalTransfer,
                                investTransfer,
                                cardPaymentTransfer));

        BalanceForecastResponse response = service.getBalanceForecast(USER_ID, 20, null, true);

        // Starting: 1500. +3000 (salary) - 500 (invest) - 1200 (rent) = 2800.
        // Internal transfer (400) neutral, card payment transfer (600) skipped.
        assertThat(response.getStartingBalance()).isEqualByComparingTo("1500.00");
        assertThat(response.getEndingBalance()).isEqualByComparingTo("2800.00");
        assertThat(response.getTotalInflows()).isEqualByComparingTo("3000.00");
        assertThat(response.getTotalOutflows()).isEqualByComparingTo("1700.00");
        assertThat(response.getEvents())
                .extracting(BalanceForecastEvent::getTitle)
                .containsExactly("Salary", "Invest", "Rent");
    }

    @Test
    @DisplayName("Should include internal transfers when filtering a single account")
    void shouldIncludeInternalTransferInSingleAccountMode() {
        Account checking = account(1L, "Checking", AccountType.CHECKING, "BRL", "1000.00");
        Account savings = account(2L, "Savings", AccountType.SAVINGS, "BRL", "500.00");

        when(accountRepository.findByUserIdAndIsActive(USER_ID, true))
                .thenReturn(List.of(checking, savings));
        when(accountRepository.findByIdAndUserId(1L, USER_ID)).thenReturn(Optional.of(checking));

        RecurringTransaction internalTransfer =
                recurring(
                        12L,
                        1L,
                        2L,
                        TransactionType.TRANSFER,
                        "400.00",
                        "Move to savings",
                        RecurringFrequency.MONTHLY,
                        TODAY.plusDays(5),
                        null);
        when(recurringTransactionRepository.findByUserIdAndIsActive(USER_ID))
                .thenReturn(List.of(internalTransfer));

        BalanceForecastResponse response = service.getBalanceForecast(USER_ID, 15, 1L, true);

        assertThat(response.isCreditCardsApplied()).isFalse();
        assertThat(response.getCurrency()).isEqualTo("BRL");
        assertThat(response.getStartingBalance()).isEqualByComparingTo("1000.00");
        assertThat(response.getEndingBalance()).isEqualByComparingTo("600.00");
        assertThat(response.getEvents()).hasSize(1);
        assertThat(response.getEvents().get(0).getSourceType())
                .isEqualTo(BalanceForecastSourceType.RECURRING_TRANSFER_OUT);
    }

    @Test
    @DisplayName("Should respect anchorDay clamping and endDate cutoff for recurring transactions")
    void shouldRespectAnchorDayAndEndDate() {
        Account checking = account(1L, "Checking", AccountType.CHECKING, "BRL", "5000.00");
        when(accountRepository.findByUserIdAndIsActive(USER_ID, true))
                .thenReturn(List.of(checking));

        RecurringTransaction endOfMonthBill =
                recurring(
                        20L,
                        1L,
                        null,
                        TransactionType.EXPENSE,
                        "100.00",
                        "Subscription",
                        RecurringFrequency.MONTHLY,
                        LocalDate.of(2026, 1, 31),
                        LocalDate.of(2026, 3, 31));
        endOfMonthBill.setAnchorDay(31);

        when(recurringTransactionRepository.findByUserIdAndIsActive(USER_ID))
                .thenReturn(List.of(endOfMonthBill));

        BalanceForecastResponse response = service.getBalanceForecast(USER_ID, 120, null, false);

        assertThat(response.getEvents())
                .extracting(BalanceForecastEvent::getDate)
                .containsExactly(
                        LocalDate.of(2026, 1, 31),
                        LocalDate.of(2026, 2, 28),
                        LocalDate.of(2026, 3, 31));
        assertThat(response.getEndingBalance()).isEqualByComparingTo("4700.00");
    }

    @Test
    @DisplayName(
            "Should deduct open and future credit card statements and roll recurring card expenses into due date")
    void shouldProjectCreditCardStatementsAndRecurringCardExpenses() {
        Account checking = account(1L, "Checking", AccountType.CHECKING, "BRL", "5000.00");
        Account card = account(2L, "Nubank", AccountType.CREDIT_CARD, "BRL", "-500.00");
        card.setStatementClosingDay(10);
        card.setStatementDueDay(17);

        when(accountRepository.findByUserIdAndIsActive(USER_ID, true))
                .thenReturn(List.of(checking, card));

        CreditCardStatementSummaryResponse currentStmt =
                CreditCardStatementSummaryResponse.builder()
                        .accountId(2L)
                        .referenceMonth("2026-01")
                        .dueDate(LocalDate.of(2026, 1, 17))
                        .status(CreditCardStatementStatus.CLOSED)
                        .remainingAmount(new BigDecimal("800.00"))
                        .projectedTotal(new BigDecimal("800.00"))
                        .futureCycle(false)
                        .build();
        CreditCardStatementSummaryResponse futureStmt =
                CreditCardStatementSummaryResponse.builder()
                        .accountId(2L)
                        .referenceMonth("2026-02")
                        .dueDate(LocalDate.of(2026, 2, 17))
                        .status(CreditCardStatementStatus.OPEN)
                        .remainingAmount(BigDecimal.ZERO)
                        .projectedTotal(new BigDecimal("350.00"))
                        .futureCycle(true)
                        .build();
        when(creditCardStatementService.listStatements(eq(USER_ID), eq(2L), anyInt()))
                .thenReturn(List.of(currentStmt, futureStmt));

        // Recurring card expense on Jan 20 falls into Feb 2026 cycle (closing 10, due 17)
        RecurringTransaction netflix =
                recurring(
                        30L,
                        2L,
                        null,
                        TransactionType.EXPENSE,
                        "50.00",
                        "Netflix",
                        RecurringFrequency.MONTHLY,
                        LocalDate.of(2026, 1, 20),
                        LocalDate.of(2026, 1, 25));
        when(recurringTransactionRepository.findByUserIdAndIsActive(USER_ID))
                .thenReturn(List.of(netflix));

        BalanceForecastResponse response = service.getBalanceForecast(USER_ID, 45, null, true);

        // Feb cycle = 350.00 (projected) + 50.00 (Netflix) = 400.00; Jan cycle = 800.00.
        assertThat(response.getTotalCreditCardOutflows()).isEqualByComparingTo("1200.00");
        assertThat(response.getEndingBalance()).isEqualByComparingTo("3800.00");
        assertThat(response.getEvents()).hasSize(2);
        assertThat(response.getEvents().get(0).getSourceType())
                .isEqualTo(BalanceForecastSourceType.CREDIT_CARD_STATEMENT);
        assertThat(response.getEvents().get(0).getStatementReferenceMonth()).isEqualTo("2026-01");
        assertThat(response.getEvents().get(0).getAmountInBaseCurrency())
                .isEqualByComparingTo("-800.00");
        assertThat(response.getEvents().get(1).getStatementReferenceMonth()).isEqualTo("2026-02");
        assertThat(response.getEvents().get(1).getAmountInBaseCurrency())
                .isEqualByComparingTo("-400.00");
        assertThat(YearMonth.parse(response.getEvents().get(1).getStatementReferenceMonth()))
                .isEqualTo(YearMonth.of(2026, 2));
    }

    @Test
    @DisplayName("Should detect negative projected balance and track lowest balance date")
    void shouldDetectNegativeProjectedBalance() {
        Account checking = account(1L, "Checking", AccountType.CHECKING, "BRL", "500.00");
        when(accountRepository.findByUserIdAndIsActive(USER_ID, true))
                .thenReturn(List.of(checking));

        RecurringTransaction bill =
                recurring(
                        40L,
                        1L,
                        null,
                        TransactionType.EXPENSE,
                        "800.00",
                        "Rent",
                        RecurringFrequency.MONTHLY,
                        TODAY.plusDays(3),
                        TODAY.plusDays(10));
        RecurringTransaction paycheck =
                recurring(
                        41L,
                        1L,
                        null,
                        TransactionType.INCOME,
                        "1000.00",
                        "Paycheck",
                        RecurringFrequency.MONTHLY,
                        TODAY.plusDays(7),
                        TODAY.plusDays(10));
        when(recurringTransactionRepository.findByUserIdAndIsActive(USER_ID))
                .thenReturn(List.of(bill, paycheck));

        BalanceForecastResponse response = service.getBalanceForecast(USER_ID, 15, null, false);

        assertThat(response.isHasNegativeBalance()).isTrue();
        assertThat(response.getLowestBalance()).isEqualByComparingTo("-300.00");
        assertThat(response.getLowestBalanceDate()).isEqualTo(TODAY.plusDays(3));
        assertThat(response.getEndingBalance()).isEqualByComparingTo("700.00");
    }

    @Test
    @DisplayName("Should throw AccountNotFoundException when requested account does not exist")
    void shouldThrowWhenAccountMissing() {
        when(accountRepository.findByUserIdAndIsActive(USER_ID, true)).thenReturn(List.of());
        when(accountRepository.findByIdAndUserId(999L, USER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getBalanceForecast(USER_ID, 30, 999L, true))
                .isInstanceOf(AccountNotFoundException.class);
    }

    private Account account(
            Long id, String name, AccountType type, String currency, String balance) {
        return Account.builder()
                .id(id)
                .userId(USER_ID)
                .name(name)
                .type(type)
                .currency(currency)
                .balance(new BigDecimal(balance))
                .isActive(true)
                .build();
    }

    private RecurringTransaction recurring(
            Long id,
            Long accountId,
            Long toAccountId,
            TransactionType type,
            String amount,
            String description,
            RecurringFrequency frequency,
            LocalDate nextOccurrence,
            LocalDate endDate) {
        return RecurringTransaction.builder()
                .id(id)
                .userId(USER_ID)
                .accountId(accountId)
                .toAccountId(toAccountId)
                .type(type)
                .amount(new BigDecimal(amount))
                .currency("BRL")
                .description(description)
                .frequency(frequency)
                .nextOccurrence(nextOccurrence)
                .endDate(endDate)
                .anchorDay(nextOccurrence.getDayOfMonth())
                .isActive(true)
                .build();
    }
}
