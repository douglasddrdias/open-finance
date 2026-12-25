package org.openfinance.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.openfinance.dto.ProjectedInstallmentResponse;
import org.openfinance.entity.Account;
import org.openfinance.entity.AccountType;
import org.openfinance.entity.CreditCardStatement;
import org.openfinance.entity.Transaction;
import org.openfinance.entity.TransactionType;
import org.openfinance.repository.CategoryRepository;
import org.openfinance.repository.CreditCardStatementRepository;
import org.openfinance.repository.TransactionRepository;

@ExtendWith(MockitoExtension.class)
@DisplayName("CreditCardInstallmentProjectionServiceImpl")
class CreditCardInstallmentProjectionServiceTest {

    @Mock private TransactionRepository transactionRepository;
    @Mock private CreditCardStatementRepository statementRepository;
    @Mock private CategoryRepository categoryRepository;

    @InjectMocks private CreditCardInstallmentProjectionServiceImpl service;

    @Test
    @DisplayName("projects remaining virtual installments and deduplicates imported next parcel")
    void shouldProjectRemainingInstallmentsWithoutDuplicatingRealOnes() {
        Account card =
                Account.builder()
                        .id(10L)
                        .userId(1L)
                        .name("Itaú Black")
                        .type(AccountType.CREDIT_CARD)
                        .currency("BRL")
                        .statementClosingDay(10)
                        .statementDueDay(17)
                        .build();

        CreditCardStatement janStmt =
                CreditCardStatement.builder()
                        .id(100L)
                        .userId(1L)
                        .accountId(10L)
                        .referenceMonth("2027-01")
                        .build();

        Transaction parcel2 =
                Transaction.builder()
                        .id(1L)
                        .userId(1L)
                        .accountId(10L)
                        .statementId(100L)
                        .type(TransactionType.EXPENSE)
                        .amount(new BigDecimal("176.49"))
                        .accountAmount(new BigDecimal("176.49"))
                        .date(LocalDate.of(2026, 12, 2))
                        .payee("Santa Cruz Acabamentos")
                        .installmentNumber(2)
                        .installmentTotal(4)
                        .isDeleted(false)
                        .build();

        when(transactionRepository.findInstallmentTransactionsForAccount(1L, 10L))
                .thenReturn(List.of(parcel2));
        when(statementRepository.findByUserIdAndAccountIdOrderByReferenceMonthDesc(1L, 10L))
                .thenReturn(List.of(janStmt));
        when(categoryRepository.findByUserId(1L)).thenReturn(List.of());

        List<ProjectedInstallmentResponse> feb =
                service.projectForMonth(1L, card, YearMonth.of(2027, 2));
        assertThat(feb).hasSize(1);
        assertThat(feb.getFirst().getInstallmentNumber()).isEqualTo(3);
        assertThat(feb.getFirst().getInstallmentTotal()).isEqualTo(4);
        assertThat(feb.getFirst().getAmount()).isEqualByComparingTo("176.49");

        BigDecimal committed =
                service.calculateCommittedFutureInstallments(1L, card, YearMonth.of(2027, 1));
        assertThat(committed).isEqualByComparingTo("352.98"); // parcels 3 and 4
    }
}
