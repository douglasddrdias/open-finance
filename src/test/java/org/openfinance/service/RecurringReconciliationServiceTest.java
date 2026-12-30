package org.openfinance.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.openfinance.dto.TransactionResponse;
import org.openfinance.entity.RecurringTransaction;
import org.openfinance.entity.Transaction;
import org.openfinance.entity.TransactionType;
import org.openfinance.mapper.TransactionMapper;
import org.openfinance.repository.NetWorthRepository;
import org.openfinance.repository.RecurringTransactionRepository;
import org.openfinance.repository.TransactionRepository;

@ExtendWith(MockitoExtension.class)
@DisplayName("RecurringReconciliationServiceImpl")
class RecurringReconciliationServiceTest {
    private static final Long USER_ID = 1L;
    private static final Long ACCOUNT_ID = 6L;
    private static final Long RULE_ID = 8L;

    @Mock private RecurringTransactionRepository recurringTransactionRepository;
    @Mock private TransactionRepository transactionRepository;
    @Mock private TransactionMapper transactionMapper;
    @Mock private TransactionService transactionService;
    @Mock private AccountService accountService;
    @Mock private NetWorthRepository netWorthRepository;
    @InjectMocks private RecurringReconciliationServiceImpl service;

    private RecurringTransaction rule() {
        return RecurringTransaction.builder()
                .id(RULE_ID)
                .userId(USER_ID)
                .accountId(ACCOUNT_ID)
                .build();
    }

    private Transaction occurrence() {
        return Transaction.builder()
                .id(1929L)
                .userId(USER_ID)
                .accountId(ACCOUNT_ID)
                .type(TransactionType.EXPENSE)
                .amount(new BigDecimal("141.09"))
                .currency("BRL")
                .date(LocalDate.of(2026, 12, 11))
                .description("Pagamento de luz")
                .recurringTransactionId(RULE_ID)
                .recurringExpectedDate(LocalDate.of(2026, 12, 11))
                .isReconciled(false)
                .isDeleted(false)
                .build();
    }

    private Transaction candidate(
            Long id, LocalDate date, String amount, Long recId, String transferId) {
        return Transaction.builder()
                .id(id)
                .userId(USER_ID)
                .accountId(ACCOUNT_ID)
                .type(TransactionType.EXPENSE)
                .amount(new BigDecimal(amount))
                .currency("BRL")
                .date(date)
                .description("PIX " + id)
                .externalReference("REF-" + id)
                .recurringTransactionId(recId)
                .transferId(transferId)
                .isReconciled(false)
                .isDeleted(false)
                .build();
    }

    @Test
    @DisplayName("Filters and sorts candidate transactions within ±15 days")
    void findsEligibleCandidatesSortedByDateAndAmount() {
        when(recurringTransactionRepository.findByIdAndUserId(RULE_ID, USER_ID))
                .thenReturn(Optional.of(rule()));
        when(transactionRepository.findByIdAndUserId(1929L, USER_ID))
                .thenReturn(Optional.of(occurrence()));

        Transaction cemig = candidate(1944L, LocalDate.of(2026, 12, 8), "108.99", null, null);
        Transaction closer = candidate(2000L, LocalDate.of(2026, 12, 10), "50.00", null, null);
        Transaction linkedToOtherRule =
                candidate(2001L, LocalDate.of(2026, 12, 11), "141.09", 99L, null);
        Transaction transfer = candidate(2002L, LocalDate.of(2026, 12, 11), "141.09", null, "tr-1");
        Transaction tooFar = candidate(2003L, LocalDate.of(2026, 11, 20), "141.09", null, null);

        when(transactionRepository.findActiveByAccountId(ACCOUNT_ID))
                .thenReturn(
                        List.of(occurrence(), cemig, closer, linkedToOtherRule, transfer, tooFar));
        when(transactionMapper.toResponse(any(Transaction.class)))
                .thenAnswer(
                        inv ->
                                TransactionResponse.builder()
                                        .id(((Transaction) inv.getArgument(0)).getId())
                                        .build());

        List<TransactionResponse> results = service.findCandidates(USER_ID, RULE_ID, 1929L);

        assertThat(results).extracting(TransactionResponse::getId).containsExactly(2000L, 1944L);
    }

    @Test
    @DisplayName(
            "Reconciles occurrence with bank transaction, soft-deletes duplicate, recalculates balance")
    void reconcilesOccurrenceSuccessfully() {
        Transaction occ = occurrence();
        Transaction bankTx = candidate(1944L, LocalDate.of(2026, 12, 8), "108.99", null, null);
        bankTx.setImportSessionId(54L);

        when(recurringTransactionRepository.findByIdAndUserId(RULE_ID, USER_ID))
                .thenReturn(Optional.of(rule()));
        when(transactionRepository.findByIdAndUserId(1929L, USER_ID)).thenReturn(Optional.of(occ));
        when(transactionRepository.findByIdAndUserId(1944L, USER_ID))
                .thenReturn(Optional.of(bankTx));
        when(transactionRepository.save(any(Transaction.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(transactionMapper.toResponse(any(Transaction.class)))
                .thenAnswer(
                        inv -> {
                            Transaction t = inv.getArgument(0);
                            return TransactionResponse.builder()
                                    .id(t.getId())
                                    .amount(t.getAmount())
                                    .date(t.getDate())
                                    .isReconciled(t.getIsReconciled())
                                    .build();
                        });

        TransactionResponse response = service.reconcileOccurrence(USER_ID, RULE_ID, 1929L, 1944L);

        assertThat(response.getId()).isEqualTo(1929L);
        assertThat(response.getAmount()).isEqualByComparingTo("108.99");
        assertThat(response.getDate()).isEqualTo(LocalDate.of(2026, 12, 8));
        assertThat(response.getIsReconciled()).isTrue();
        assertThat(occ.getExternalReference()).isEqualTo("REF-1944");
        assertThat(occ.getDescription()).isEqualTo("Pagamento de luz");
        assertThat(occ.getImportSessionId()).isEqualTo(54L);
        assertThat(occ.getRecurringExpectedDate()).isEqualTo(LocalDate.of(2026, 12, 11));
        assertThat(bankTx.getIsDeleted()).isTrue();
        verify(transactionService).syncTransactionFts(occ, "Pagamento de luz", null);
        verify(accountService).recalculateBalance(ACCOUNT_ID, USER_ID);
    }

    @Test
    @DisplayName("Rejects reconciling an already reconciled occurrence")
    void rejectsAlreadyReconciledOccurrence() {
        Transaction occ = occurrence();
        occ.setIsReconciled(true);
        when(recurringTransactionRepository.findByIdAndUserId(RULE_ID, USER_ID))
                .thenReturn(Optional.of(rule()));
        when(transactionRepository.findByIdAndUserId(1929L, USER_ID)).thenReturn(Optional.of(occ));

        assertThatThrownBy(() -> service.reconcileOccurrence(USER_ID, RULE_ID, 1929L, 1944L))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("Finds eligible upcoming candidates for an income rule within ±15 days")
    void findsUpcomingCandidatesForIncomeRule() {
        RecurringTransaction incomeRule =
                RecurringTransaction.builder()
                        .id(11L)
                        .userId(USER_ID)
                        .accountId(ACCOUNT_ID)
                        .type(TransactionType.INCOME)
                        .amount(new BigDecimal("6200.00"))
                        .currency("BRL")
                        .description("recebimento do salário")
                        .frequency(org.openfinance.entity.RecurringFrequency.MONTHLY)
                        .anchorDay(9)
                        .nextOccurrence(LocalDate.of(2026, 12, 9))
                        .isActive(true)
                        .build();
        Transaction salary =
                Transaction.builder()
                        .id(1936L)
                        .userId(USER_ID)
                        .accountId(ACCOUNT_ID)
                        .type(TransactionType.INCOME)
                        .amount(new BigDecimal("9989.25"))
                        .currency("BRL")
                        .date(LocalDate.of(2026, 12, 4))
                        .description("REMUNERACAO SALARIO")
                        .isReconciled(false)
                        .isDeleted(false)
                        .build();
        Transaction expense = candidate(1944L, LocalDate.of(2026, 12, 8), "108.99", null, null);
        Transaction alreadyLinked =
                Transaction.builder()
                        .id(1999L)
                        .userId(USER_ID)
                        .accountId(ACCOUNT_ID)
                        .type(TransactionType.INCOME)
                        .amount(new BigDecimal("6200.00"))
                        .currency("BRL")
                        .date(LocalDate.of(2026, 12, 9))
                        .recurringTransactionId(11L)
                        .isReconciled(false)
                        .isDeleted(false)
                        .build();

        when(recurringTransactionRepository.findByIdAndUserId(11L, USER_ID))
                .thenReturn(Optional.of(incomeRule));
        when(transactionRepository.findActiveByAccountId(ACCOUNT_ID))
                .thenReturn(List.of(salary, expense, alreadyLinked));
        when(transactionMapper.toResponse(any(Transaction.class)))
                .thenAnswer(
                        inv ->
                                TransactionResponse.builder()
                                        .id(((Transaction) inv.getArgument(0)).getId())
                                        .build());

        List<TransactionResponse> results = service.findUpcomingCandidates(USER_ID, 11L);

        assertThat(results).extracting(TransactionResponse::getId).containsExactly(1936L);
    }

    @Test
    @DisplayName("Links upcoming occurrence directly and advances nextOccurrence")
    void reconcilesUpcomingOccurrenceAndAdvancesSchedule() {
        RecurringTransaction incomeRule =
                RecurringTransaction.builder()
                        .id(11L)
                        .userId(USER_ID)
                        .accountId(ACCOUNT_ID)
                        .type(TransactionType.INCOME)
                        .amount(new BigDecimal("6200.00"))
                        .currency("BRL")
                        .categoryId(99L)
                        .description("recebimento do salário")
                        .notes("Salário mensal")
                        .frequency(org.openfinance.entity.RecurringFrequency.MONTHLY)
                        .anchorDay(9)
                        .nextOccurrence(LocalDate.of(2026, 12, 9))
                        .isActive(true)
                        .build();
        Transaction salary =
                Transaction.builder()
                        .id(1936L)
                        .userId(USER_ID)
                        .accountId(ACCOUNT_ID)
                        .type(TransactionType.INCOME)
                        .amount(new BigDecimal("9989.25"))
                        .currency("BRL")
                        .date(LocalDate.of(2026, 12, 4))
                        .description("REMUNERACAO SALARIO")
                        .externalReference("20261204001")
                        .isReconciled(false)
                        .isDeleted(false)
                        .build();

        when(recurringTransactionRepository.findByIdAndUserId(11L, USER_ID))
                .thenReturn(Optional.of(incomeRule));
        when(transactionRepository.findByIdAndUserId(1936L, USER_ID))
                .thenReturn(Optional.of(salary));
        when(transactionRepository.save(any(Transaction.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(transactionMapper.toResponse(any(Transaction.class)))
                .thenAnswer(
                        inv -> {
                            Transaction t = inv.getArgument(0);
                            return TransactionResponse.builder()
                                    .id(t.getId())
                                    .amount(t.getAmount())
                                    .date(t.getDate())
                                    .isReconciled(t.getIsReconciled())
                                    .recurringTransactionId(t.getRecurringTransactionId())
                                    .recurringExpectedDate(t.getRecurringExpectedDate())
                                    .build();
                        });

        TransactionResponse response = service.reconcileUpcomingOccurrence(USER_ID, 11L, 1936L);

        assertThat(response.getId()).isEqualTo(1936L);
        assertThat(response.getAmount()).isEqualByComparingTo("9989.25");
        assertThat(response.getDate()).isEqualTo(LocalDate.of(2026, 12, 4));
        assertThat(response.getIsReconciled()).isTrue();
        assertThat(response.getRecurringTransactionId()).isEqualTo(11L);
        assertThat(response.getRecurringExpectedDate()).isEqualTo(LocalDate.of(2026, 12, 9));
        assertThat(salary.getCategoryId()).isEqualTo(99L);
        assertThat(salary.getDescription()).isEqualTo("recebimento do salário");
        assertThat(salary.getNotes()).isEqualTo("Salário mensal");
        assertThat(incomeRule.getNextOccurrence()).isEqualTo(LocalDate.of(2027, 1, 9));
        verify(transactionService)
                .syncTransactionFts(salary, "recebimento do salário", "Salário mensal");
        verify(recurringTransactionRepository).save(incomeRule);
    }
}
