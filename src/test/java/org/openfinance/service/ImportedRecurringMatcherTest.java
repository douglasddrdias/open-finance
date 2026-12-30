package org.openfinance.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.openfinance.dto.ImportedTransaction;
import org.openfinance.dto.ImportedTransaction.RecurringMatch;
import org.openfinance.dto.ImportedTransaction.RecurringMatchAction;
import org.openfinance.dto.ImportedTransaction.RecurringMatchKind;
import org.openfinance.entity.RecurringFrequency;
import org.openfinance.entity.RecurringTransaction;
import org.openfinance.entity.Transaction;
import org.openfinance.entity.TransactionType;
import org.openfinance.repository.RecurringTransactionRepository;
import org.openfinance.repository.TransactionRepository;

@ExtendWith(MockitoExtension.class)
@DisplayName("ImportedRecurringMatcher")
class ImportedRecurringMatcherTest {
    private static final Long USER_ID = 1L;
    private static final Long ACCOUNT_ID = 10L;

    @Mock private TransactionRepository transactionRepository;
    @Mock private RecurringTransactionRepository recurringTransactionRepository;

    private RecurringTransaction rule(
            Long id, String description, String payee, BigDecimal amount, LocalDate next, int tol) {
        return RecurringTransaction.builder()
                .id(id)
                .userId(USER_ID)
                .accountId(ACCOUNT_ID)
                .type(TransactionType.EXPENSE)
                .description(description)
                .payee(payee)
                .amount(amount)
                .currency("BRL")
                .frequency(RecurringFrequency.MONTHLY)
                .nextOccurrence(next)
                .dateToleranceDays(tol)
                .isActive(true)
                .build();
    }

    private Transaction occurrence(
            Long txId, Long ruleId, String description, BigDecimal amount, LocalDate expectedDate) {
        return Transaction.builder()
                .id(txId)
                .userId(USER_ID)
                .accountId(ACCOUNT_ID)
                .type(TransactionType.EXPENSE)
                .description(description)
                .amount(amount)
                .currency("BRL")
                .date(expectedDate)
                .recurringTransactionId(ruleId)
                .recurringExpectedDate(expectedDate)
                .isReconciled(false)
                .isDeleted(false)
                .build();
    }

    private ImportedTransaction bankRow(String payee, BigDecimal signedAmount, LocalDate date) {
        return ImportedTransaction.builder()
                .payee(payee)
                .originalPayee(payee)
                .description(payee)
                .amount(signedAmount)
                .currency("BRL")
                .transactionDate(date)
                .build();
    }

    @Test
    @DisplayName("Auto-links exact amount within date tolerance for existing occurrence")
    void autoLinksExactAmountExistingOccurrence() {
        RecurringTransaction spotify =
                rule(
                        1L,
                        "Pagamento do Spotify para o Lucas",
                        null,
                        new BigDecimal("10.00"),
                        LocalDate.of(2027, 1, 11),
                        5);
        Transaction dec =
                occurrence(
                        100L,
                        1L,
                        "Pagamento do Spotify para o Lucas",
                        new BigDecimal("10.00"),
                        LocalDate.of(2026, 12, 11));
        when(recurringTransactionRepository.findByUserIdAndAccountId(USER_ID, ACCOUNT_ID))
                .thenReturn(List.of(spotify));
        when(transactionRepository.findActiveByAccountId(ACCOUNT_ID)).thenReturn(List.of(dec));

        ImportedTransaction row =
                bankRow("PIX TRANSF D05 12", new BigDecimal("-10.00"), LocalDate.of(2026, 12, 7));

        ImportedRecurringMatcher.match(
                List.of(row),
                Map.of(),
                ACCOUNT_ID,
                USER_ID,
                transactionRepository,
                recurringTransactionRepository);

        assertThat(row.getRecurringMatch()).isNotNull();
        assertThat(row.getRecurringMatch().getKind())
                .isEqualTo(RecurringMatchKind.EXISTING_OCCURRENCE);
        assertThat(row.getRecurringMatch().getTransactionId()).isEqualTo(100L);
        assertThat(row.getRecurringMatch().getAction()).isEqualTo(RecurringMatchAction.LINK);
        assertThat(row.getRecurringMatch().isAutoMatched()).isTrue();
    }

    @Test
    @DisplayName("Auto-links upcoming occurrence early when payee/description token matches")
    void autoLinksUpcomingOccurrenceByTokenMatchWithDifferentAmount() {
        RecurringTransaction cemig =
                rule(
                        2L,
                        "Pagamento de luz",
                        "CEMIG",
                        new BigDecimal("141.09"),
                        LocalDate.of(2026, 12, 11),
                        5);
        when(recurringTransactionRepository.findByUserIdAndAccountId(USER_ID, ACCOUNT_ID))
                .thenReturn(List.of(cemig));
        when(transactionRepository.findActiveByAccountId(ACCOUNT_ID)).thenReturn(List.of());

        ImportedTransaction row =
                bankRow(
                        "PIX QRS CEMIG D08 12",
                        new BigDecimal("-108.99"),
                        LocalDate.of(2026, 12, 8));

        ImportedRecurringMatcher.match(
                List.of(row),
                Map.of(),
                ACCOUNT_ID,
                USER_ID,
                transactionRepository,
                recurringTransactionRepository);

        assertThat(row.getRecurringMatch()).isNotNull();
        assertThat(row.getRecurringMatch().getKind())
                .isEqualTo(RecurringMatchKind.UPCOMING_OCCURRENCE);
        assertThat(row.getRecurringMatch().getRecurringTransactionId()).isEqualTo(2L);
        assertThat(row.getRecurringMatch().getAmountDiff()).isEqualByComparingTo("-32.10");
        assertThat(row.getRecurringMatch().getAction()).isEqualTo(RecurringMatchAction.LINK);
    }

    @Test
    @DisplayName(
            "Does not auto-link unrelated description and different amount, but offers candidate")
    void offersCandidateWithoutAutoLinkingWhenAmountAndTextDiffer() {
        RecurringTransaction luz =
                rule(
                        3L,
                        "Pagamento de luz",
                        null,
                        new BigDecimal("141.09"),
                        LocalDate.of(2026, 12, 11),
                        5);
        when(recurringTransactionRepository.findByUserIdAndAccountId(USER_ID, ACCOUNT_ID))
                .thenReturn(List.of(luz));
        when(transactionRepository.findActiveByAccountId(ACCOUNT_ID)).thenReturn(List.of());

        ImportedTransaction row =
                bankRow(
                        "PIX QRS CEMIG D08 12",
                        new BigDecimal("-108.99"),
                        LocalDate.of(2026, 12, 8));

        ImportedRecurringMatcher.match(
                List.of(row),
                Map.of(),
                ACCOUNT_ID,
                USER_ID,
                transactionRepository,
                recurringTransactionRepository);

        assertThat(row.getRecurringMatch()).isNull();
        assertThat(row.getRecurringCandidates()).hasSize(1);
        assertThat(row.getRecurringCandidates().getFirst().getRecurringTransactionId())
                .isEqualTo(3L);
        assertThat(row.getRecurringCandidates().getFirst().getAmountDiff())
                .isEqualByComparingTo("-32.10");
    }

    @Test
    @DisplayName("Ignores occurrences outside date tolerance, reconciled, or with external ref")
    void filtersOutInvalidCandidates() {
        RecurringTransaction far =
                rule(
                        4L,
                        "Netflix",
                        "Netflix",
                        new BigDecimal("34.00"),
                        LocalDate.of(2026, 12, 20),
                        5);
        Transaction reconciled =
                occurrence(
                        201L, 4L, "Netflix", new BigDecimal("34.00"), LocalDate.of(2026, 12, 11));
        reconciled.setIsReconciled(true);
        Transaction withRef =
                occurrence(
                        202L, 4L, "Netflix", new BigDecimal("34.00"), LocalDate.of(2026, 12, 11));
        withRef.setExternalReference("20261211001");

        when(recurringTransactionRepository.findByUserIdAndAccountId(USER_ID, ACCOUNT_ID))
                .thenReturn(List.of(far));
        when(transactionRepository.findActiveByAccountId(ACCOUNT_ID))
                .thenReturn(List.of(reconciled, withRef));

        ImportedTransaction row =
                bankRow("NETFLIX", new BigDecimal("-34.00"), LocalDate.of(2026, 12, 11));

        ImportedRecurringMatcher.match(
                List.of(row),
                Map.of(),
                ACCOUNT_ID,
                USER_ID,
                transactionRepository,
                recurringTransactionRepository);

        assertThat(row.getRecurringCandidates()).isEmpty();
        assertThat(row.getRecurringMatch()).isNull();
    }

    @Test
    @DisplayName("Enforces 1-to-1 exclusivity across multiple bank rows")
    void enforcesOneToOneExclusivity() {
        RecurringTransaction netflix =
                rule(
                        5L,
                        "Netflix",
                        "Rizller",
                        new BigDecimal("34.00"),
                        LocalDate.of(2026, 12, 11),
                        5);
        when(recurringTransactionRepository.findByUserIdAndAccountId(USER_ID, ACCOUNT_ID))
                .thenReturn(List.of(netflix));
        when(transactionRepository.findActiveByAccountId(ACCOUNT_ID)).thenReturn(List.of());

        ImportedTransaction first =
                bankRow("PIX RIZLLER 1", new BigDecimal("-34.00"), LocalDate.of(2026, 12, 10));
        ImportedTransaction second =
                bankRow("PIX RIZLLER 2", new BigDecimal("-34.00"), LocalDate.of(2026, 12, 11));

        ImportedRecurringMatcher.match(
                List.of(first, second),
                Map.of(),
                ACCOUNT_ID,
                USER_ID,
                transactionRepository,
                recurringTransactionRepository);

        assertThat(first.getRecurringMatch()).isNotNull();
        assertThat(second.getRecurringMatch()).isNull();
    }

    @Test
    @DisplayName("Preserves explicit IMPORT_NEW user override")
    void preservesImportNewOverride() {
        RecurringTransaction spotify =
                rule(
                        6L,
                        "Spotify",
                        "Lucas",
                        new BigDecimal("10.00"),
                        LocalDate.of(2026, 12, 11),
                        5);
        when(recurringTransactionRepository.findByUserIdAndAccountId(USER_ID, ACCOUNT_ID))
                .thenReturn(List.of(spotify));
        when(transactionRepository.findActiveByAccountId(ACCOUNT_ID)).thenReturn(List.of());

        ImportedTransaction row =
                bankRow("PIX LUCAS", new BigDecimal("-10.00"), LocalDate.of(2026, 12, 7));
        row.setRecurringMatch(
                RecurringMatch.builder()
                        .kind(RecurringMatchKind.UPCOMING_OCCURRENCE)
                        .recurringTransactionId(6L)
                        .expectedDate(LocalDate.of(2026, 12, 11))
                        .action(RecurringMatchAction.IMPORT_NEW)
                        .autoMatched(false)
                        .build());

        ImportedRecurringMatcher.match(
                List.of(row),
                Map.of(),
                ACCOUNT_ID,
                USER_ID,
                transactionRepository,
                recurringTransactionRepository);

        assertThat(row.getRecurringMatch()).isNotNull();
        assertThat(row.getRecurringMatch().getAction()).isEqualTo(RecurringMatchAction.IMPORT_NEW);
    }
}
