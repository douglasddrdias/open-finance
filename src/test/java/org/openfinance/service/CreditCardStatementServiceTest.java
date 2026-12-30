package org.openfinance.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.openfinance.dto.CreditCardOverviewResponse;
import org.openfinance.dto.CreditCardStatementDetailResponse;
import org.openfinance.dto.PayCreditCardStatementRequest;
import org.openfinance.dto.TransactionRequest;
import org.openfinance.dto.TransactionResponse;
import org.openfinance.entity.Account;
import org.openfinance.entity.AccountType;
import org.openfinance.entity.CreditCardStatement;
import org.openfinance.entity.CreditCardStatementPayment;
import org.openfinance.entity.CreditCardStatementStatus;
import org.openfinance.entity.Transaction;
import org.openfinance.entity.TransactionType;
import org.openfinance.mapper.TransactionMapper;
import org.openfinance.repository.AccountRepository;
import org.openfinance.repository.CategoryRepository;
import org.openfinance.repository.CreditCardStatementPaymentRepository;
import org.openfinance.repository.CreditCardStatementRepository;
import org.openfinance.repository.TransactionRepository;

@ExtendWith(MockitoExtension.class)
@DisplayName("CreditCardStatementServiceImpl")
class CreditCardStatementServiceTest {

    @Mock private AccountRepository accountRepository;
    @Mock private CreditCardStatementRepository statementRepository;
    @Mock private CreditCardStatementPaymentRepository paymentRepository;
    @Mock private TransactionRepository transactionRepository;
    @Mock private CategoryRepository categoryRepository;
    @Mock private TransactionMapper transactionMapper;
    @Mock private TransactionService transactionService;
    @Mock private CreditCardInstallmentProjectionService projectionService;

    @InjectMocks private CreditCardStatementServiceImpl service;

    @Test
    @DisplayName(
            "computes credit card overview including limit utilization and future installments")
    void shouldComputeCardOverviewWithLimitAndFutureInstallments() {
        Account card =
                Account.builder()
                        .id(2L)
                        .userId(1L)
                        .name("Itaú Black")
                        .type(AccountType.CREDIT_CARD)
                        .currency("BRL")
                        .balance(new BigDecimal("-2000.00"))
                        .creditLimit(new BigDecimal("10000.00"))
                        .statementClosingDay(10)
                        .statementDueDay(17)
                        .isActive(true)
                        .build();

        when(accountRepository.findByIdAndUserId(2L, 1L)).thenReturn(Optional.of(card));
        when(statementRepository.findByUserIdAndAccountIdAndReferenceMonth(eq(1L), eq(2L), any()))
                .thenReturn(Optional.empty());
        when(projectionService.projectForMonth(eq(1L), eq(card), any(YearMonth.class)))
                .thenReturn(List.of());
        when(projectionService.calculateCommittedFutureInstallments(
                        eq(1L), eq(card), any(YearMonth.class)))
                .thenReturn(new BigDecimal("1500.00"));
        when(transactionRepository.findUnassignedForAccountInPeriod(
                        eq(1L), eq(2L), any(LocalDate.class), any(LocalDate.class)))
                .thenReturn(List.of());

        CreditCardOverviewResponse overview = service.getCardOverview(1L, 2L);

        assertThat(overview.getCreditLimit()).isEqualByComparingTo("10000.00");
        assertThat(overview.getCurrentDebt()).isEqualByComparingTo("2000.00");
        assertThat(overview.getCommittedFutureInstallments()).isEqualByComparingTo("1500.00");
        assertThat(overview.getUsedLimit()).isEqualByComparingTo("3500.00");
        assertThat(overview.getAvailableLimit()).isEqualByComparingTo("6500.00");
        assertThat(overview.getUtilizationPercent()).isEqualByComparingTo("35.00");
    }

    @Test
    @DisplayName("pays a statement via linked TRANSFER and marks status PAID")
    void shouldPayStatementViaTransferAndUpdateStatus() {
        Account card =
                Account.builder()
                        .id(2L)
                        .userId(1L)
                        .name("Itaú Black")
                        .type(AccountType.CREDIT_CARD)
                        .currency("BRL")
                        .statementClosingDay(10)
                        .statementDueDay(17)
                        .isActive(true)
                        .build();
        Account checking =
                Account.builder()
                        .id(1L)
                        .userId(1L)
                        .name("Conta Itaú")
                        .type(AccountType.CHECKING)
                        .currency("BRL")
                        .isActive(true)
                        .build();
        CreditCardStatement statement =
                CreditCardStatement.builder()
                        .id(50L)
                        .userId(1L)
                        .accountId(2L)
                        .referenceMonth("2027-01")
                        .periodStart(LocalDate.of(2026, 12, 11))
                        .periodEnd(LocalDate.of(2027, 1, 10))
                        .closingDate(LocalDate.of(2027, 1, 10))
                        .dueDate(LocalDate.of(2027, 1, 17))
                        .declaredTotal(new BigDecimal("500.00"))
                        .status(CreditCardStatementStatus.CLOSED)
                        .build();

        Transaction destLeg =
                Transaction.builder()
                        .id(99L)
                        .userId(1L)
                        .accountId(2L)
                        .type(TransactionType.INCOME)
                        .amount(new BigDecimal("500.00"))
                        .transferId("xfer-1")
                        .date(LocalDate.of(2027, 1, 15))
                        .build();

        CreditCardStatementPayment savedPayment =
                CreditCardStatementPayment.builder()
                        .id(7L)
                        .userId(1L)
                        .statementId(50L)
                        .transactionId(99L)
                        .amountApplied(new BigDecimal("500.00"))
                        .build();

        when(statementRepository.findByIdAndUserId(50L, 1L)).thenReturn(Optional.of(statement));
        when(accountRepository.findByIdAndUserId(2L, 1L)).thenReturn(Optional.of(card));
        when(accountRepository.findByIdAndUserId(1L, 1L)).thenReturn(Optional.of(checking));
        when(transactionService.createTransfer(eq(1L), any(TransactionRequest.class)))
                .thenReturn(TransactionResponse.builder().id(98L).transferId("xfer-1").build());
        when(transactionRepository.findByUserIdAndTransferId(1L, "xfer-1"))
                .thenReturn(List.of(destLeg));
        when(paymentRepository.save(any(CreditCardStatementPayment.class)))
                .thenReturn(savedPayment);
        when(paymentRepository.findByStatementIdOrderByCreatedAtAsc(50L))
                .thenReturn(List.of(savedPayment));
        when(statementRepository.findByUserIdAndAccountIdAndReferenceMonth(1L, 2L, "2027-01"))
                .thenReturn(Optional.of(statement));
        when(transactionRepository.findByUserIdAndStatementIdAndIsDeletedFalseOrderByDateDescIdDesc(
                        1L, 50L))
                .thenReturn(List.of());
        when(transactionRepository.findUnassignedForAccountInPeriod(
                        eq(1L), eq(2L), any(LocalDate.class), any(LocalDate.class)))
                .thenReturn(List.of());
        when(projectionService.projectForMonth(1L, card, YearMonth.of(2027, 1)))
                .thenReturn(List.of());
        when(accountRepository.findByUserId(1L)).thenReturn(List.of(checking, card));
        when(transactionRepository.findByIdAndUserId(99L, 1L)).thenReturn(Optional.of(destLeg));

        PayCreditCardStatementRequest req =
                PayCreditCardStatementRequest.builder()
                        .sourceAccountId(1L)
                        .amount(new BigDecimal("500.00"))
                        .paymentDate(LocalDate.of(2027, 1, 15))
                        .build();

        CreditCardStatementDetailResponse detail = service.payStatement(1L, 50L, req);

        verify(transactionService).createTransfer(eq(1L), any(TransactionRequest.class));
        assertThat(detail.getSummary().getStatus()).isEqualTo(CreditCardStatementStatus.PAID);
        assertThat(detail.getSummary().getPaidAmount()).isEqualByComparingTo("500.00");
        assertThat(detail.getSummary().getRemainingAmount()).isEqualByComparingTo("0.00");
    }
}
