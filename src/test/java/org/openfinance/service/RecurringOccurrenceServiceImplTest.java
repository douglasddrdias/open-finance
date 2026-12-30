package org.openfinance.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.openfinance.dto.TransactionRequest;
import org.openfinance.entity.Account;
import org.openfinance.entity.RecurringFrequency;
import org.openfinance.entity.RecurringTransaction;
import org.openfinance.entity.TransactionType;
import org.openfinance.repository.AccountRepository;
import org.openfinance.repository.RecurringTransactionRepository;
import org.springframework.jdbc.core.JdbcTemplate;

@ExtendWith(MockitoExtension.class)
@DisplayName("RecurringOccurrenceServiceImpl")
class RecurringOccurrenceServiceImplTest {
    @Mock private RecurringTransactionRepository recurringRepository;
    @Mock private AccountRepository accountRepository;
    @Mock private TransactionService transactionService;
    @Mock private JdbcTemplate jdbc;
    @InjectMocks private RecurringOccurrenceServiceImpl service;

    @Test
    @DisplayName("Sets recurringTransactionId and recurringExpectedDate when posting occurrence")
    void setsRecurringLinkFieldsOnGeneratedTransaction() {
        LocalDate expectedDate = LocalDate.of(2026, 12, 11);
        RecurringTransaction template =
                RecurringTransaction.builder()
                        .id(42L)
                        .userId(7L)
                        .accountId(9L)
                        .type(TransactionType.EXPENSE)
                        .amount(new BigDecimal("34.00"))
                        .currency("BRL")
                        .categoryId(5L)
                        .description("Netflix")
                        .payee("Rizller")
                        .frequency(RecurringFrequency.MONTHLY)
                        .anchorDay(11)
                        .nextOccurrence(expectedDate)
                        .isActive(true)
                        .build();

        when(jdbc.update(anyString(), eq(42L), eq(7L))).thenReturn(1);
        when(recurringRepository.findByIdAndUserId(42L, 7L)).thenReturn(Optional.of(template));
        when(accountRepository.findByIdAndUserId(9L, 7L))
                .thenReturn(Optional.of(Account.builder().id(9L).isActive(true).build()));

        boolean posted = service.post(42L, 7L, expectedDate);

        assertThat(posted).isTrue();
        ArgumentCaptor<TransactionRequest> captor =
                ArgumentCaptor.forClass(TransactionRequest.class);
        verify(transactionService).createTransaction(eq(7L), captor.capture());
        assertThat(captor.getValue().getRecurringTransactionId()).isEqualTo(42L);
        assertThat(captor.getValue().getRecurringExpectedDate()).isEqualTo(expectedDate);
        assertThat(template.getNextOccurrence()).isEqualTo(LocalDate.of(2027, 1, 11));
        verify(recurringRepository).save(any(RecurringTransaction.class));
    }
}
