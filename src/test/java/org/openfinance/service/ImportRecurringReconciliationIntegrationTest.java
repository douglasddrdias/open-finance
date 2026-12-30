package org.openfinance.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openfinance.config.TestDatabaseConfig;
import org.openfinance.dto.AccountRequest;
import org.openfinance.dto.ImportedTransaction;
import org.openfinance.dto.ImportedTransaction.RecurringMatchKind;
import org.openfinance.dto.LoginRequest;
import org.openfinance.dto.LoginResponse;
import org.openfinance.dto.RecurringTransactionRequest;
import org.openfinance.dto.TransactionRequest;
import org.openfinance.dto.UserRegistrationRequest;
import org.openfinance.entity.AccountType;
import org.openfinance.entity.Currency;
import org.openfinance.entity.ImportSession;
import org.openfinance.entity.OperationHistory;
import org.openfinance.entity.RecurringFrequency;
import org.openfinance.entity.RecurringTransaction;
import org.openfinance.entity.Transaction;
import org.openfinance.entity.TransactionType;
import org.openfinance.repository.AccountRepository;
import org.openfinance.repository.CurrencyRepository;
import org.openfinance.repository.OperationHistoryRepository;
import org.openfinance.repository.RecurringTransactionRepository;
import org.openfinance.repository.TransactionRepository;
import org.openfinance.repository.UserRepository;
import org.openfinance.security.EncryptionContext;
import org.openfinance.security.EncryptionKeyCache;
import org.openfinance.util.DatabaseCleanupService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Pageable;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@Import(TestDatabaseConfig.class)
@ActiveProfiles("test")
@DisplayName("Recurring reconciliation during import confirmation and undo")
class ImportRecurringReconciliationIntegrationTest {
    @MockBean private ExchangeRateService exchangeRateService;
    @Autowired private UserService userService;
    @Autowired private AuthService authService;
    @Autowired private EncryptionKeyCache encryptionKeyCache;
    @Autowired private FileStorageService files;
    @Autowired private ImportService imports;
    @Autowired private AccountService accountService;
    @Autowired private RecurringTransactionService recurringService;
    @Autowired private RecurringReconciliationService reconciliationService;
    @Autowired private TransactionService transactionService;
    @Autowired private OperationHistoryService operationHistoryService;
    @Autowired private AccountRepository accounts;
    @Autowired private TransactionRepository transactions;
    @Autowired private RecurringTransactionRepository recurringRepository;
    @Autowired private OperationHistoryRepository historyRepository;
    @Autowired private CurrencyRepository currencies;
    @Autowired private UserRepository users;
    @Autowired private DatabaseCleanupService cleanup;

    private Long userId;
    private Long accountId;

    @BeforeEach
    void setUp() {
        cleanup.execute();
        currencies.save(Currency.builder().code("BRL").name("Real").symbol("R$").build());
        lenient()
                .when(exchangeRateService.getExchangeRate(anyString(), anyString(), any()))
                .thenReturn(BigDecimal.ONE);
        lenient()
                .when(exchangeRateService.convert(any(), anyString(), anyString()))
                .thenAnswer(call -> call.getArgument(0));
        lenient()
                .when(exchangeRateService.convert(any(), anyString(), anyString(), any()))
                .thenAnswer(call -> call.getArgument(0));

        userService.registerUser(
                UserRegistrationRequest.builder()
                        .username("recuser")
                        .email("rec@example.com")
                        .password("Password123!")
                        .masterPassword("Master123!")
                        .skipSeeding(true)
                        .build());
        userId = users.findByUsername("recuser").orElseThrow().getId();
        userService.updateBaseCurrency(userId, "BRL");
        LoginResponse login =
                authService.login(
                        LoginRequest.builder()
                                .username("recuser")
                                .password("Password123!")
                                .masterPassword("Master123!")
                                .build());
        EncryptionContext.setKey(
                encryptionKeyCache.getKeyBySessionToken(login.getEncryptionKey()).orElseThrow());

        accountId =
                accountService
                        .createAccount(
                                userId,
                                AccountRequest.builder()
                                        .name("Checking")
                                        .type(AccountType.CHECKING)
                                        .currency("BRL")
                                        .initialBalance(new BigDecimal("1000.00"))
                                        .build())
                        .getId();
    }

    @AfterEach
    void tearDown() {
        EncryptionContext.clear();
    }

    @Test
    @DisplayName("Reconciles existing occurrence and advances upcoming occurrence, with undo")
    void reconcilesExistingAndUpcomingAndSupportsUndo() throws Exception {
        // 1. Existing unreconciled occurrence (variable electricity bill).
        Long luzRuleId =
                recurringService
                        .createRecurringTransaction(
                                userId,
                                RecurringTransactionRequest.builder()
                                        .accountId(accountId)
                                        .type(TransactionType.EXPENSE)
                                        .amount(new BigDecimal("141.09"))
                                        .currency("BRL")
                                        .description("Pagamento de luz")
                                        .payee("CEMIG")
                                        .frequency(RecurringFrequency.MONTHLY)
                                        .nextOccurrence(LocalDate.of(2027, 1, 11))
                                        .build())
                        .getId();
        Long luzTxId =
                transactionService
                        .createTransaction(
                                userId,
                                TransactionRequest.builder()
                                        .accountId(accountId)
                                        .type(TransactionType.EXPENSE)
                                        .amount(new BigDecimal("141.09"))
                                        .currency("BRL")
                                        .date(LocalDate.of(2026, 12, 11))
                                        .description("Pagamento de luz")
                                        .payee("CEMIG")
                                        .recurringTransactionId(luzRuleId)
                                        .recurringExpectedDate(LocalDate.of(2026, 12, 11))
                                        .isReconciled(false)
                                        .build())
                        .getId();

        // 2. Upcoming occurrence (Netflix due 2026-12-11, paid early 2026-12-07).
        Long netflixRuleId =
                recurringService
                        .createRecurringTransaction(
                                userId,
                                RecurringTransactionRequest.builder()
                                        .accountId(accountId)
                                        .type(TransactionType.EXPENSE)
                                        .amount(new BigDecimal("34.00"))
                                        .currency("BRL")
                                        .description("Pagamento Netflix")
                                        .payee("Rizller")
                                        .frequency(RecurringFrequency.MONTHLY)
                                        .nextOccurrence(LocalDate.of(2026, 12, 11))
                                        .build())
                        .getId();

        // Import an OFX with both payments.
        String ofx =
                """
                OFXHEADER:100
                DATA:OFXSGML
                VERSION:102
                <OFX>
                <BANKMSGSRSV1>
                <STMTTRNRS>
                <STMTRS>
                <CURDEF>BRL
                <BANKACCTFROM><BANKID>341<ACCTID>0625773635<ACCTTYPE>CHECKING</BANKACCTFROM>
                <BANKTRANLIST>
                <STMTTRN><TRNTYPE>DEBIT<DTPOSTED>20261208<TRNAMT>-108.99<FITID>20261208002<MEMO>PIX QRS CEMIG D08 12</STMTTRN>
                <STMTTRN><TRNTYPE>DEBIT<DTPOSTED>20261207<TRNAMT>-34.00<FITID>20261207002<MEMO>PIX TRANSF RIZLLER05 12</STMTTRN>
                </BANKTRANLIST>
                </STMTRS>
                </STMTTRNRS>
                </BANKMSGSRSV1>
                </OFX>
                """;
        String uploadId =
                files.storeFile(
                        new MockMultipartFile(
                                "file",
                                "dec.ofx",
                                "application/octet-stream",
                                ofx.getBytes(StandardCharsets.UTF_8)),
                        userId);
        ImportSession session = imports.startImport(uploadId, userId, accountId, "dec.ofx");
        List<ImportedTransaction> reviewed = imports.reviewTransactions(session.getId(), userId);

        assertThat(reviewed).hasSize(2);
        ImportedTransaction cemigRow =
                reviewed.stream()
                        .filter(r -> r.getReferenceNumber().equals("20261208002"))
                        .findFirst()
                        .orElseThrow();
        ImportedTransaction netflixRow =
                reviewed.stream()
                        .filter(r -> r.getReferenceNumber().equals("20261207002"))
                        .findFirst()
                        .orElseThrow();
        assertThat(cemigRow.getRecurringMatch()).isNotNull();
        assertThat(cemigRow.getRecurringMatch().getKind())
                .isEqualTo(RecurringMatchKind.EXISTING_OCCURRENCE);
        assertThat(cemigRow.getRecurringMatch().getTransactionId()).isEqualTo(luzTxId);
        assertThat(netflixRow.getRecurringMatch()).isNotNull();
        assertThat(netflixRow.getRecurringMatch().getKind())
                .isEqualTo(RecurringMatchKind.UPCOMING_OCCURRENCE);
        assertThat(netflixRow.getRecurringMatch().getRecurringTransactionId())
                .isEqualTo(netflixRuleId);

        // Save review and confirm.
        imports.updateParsedTransactions(session.getId(), reviewed, userId);
        imports.confirmImport(session.getId(), userId, accountId, Map.of(), true);

        // Verify no duplicates created: exactly 2 active transactions total.
        List<Transaction> active = transactions.findActiveByAccountId(accountId);
        assertThat(active).hasSize(2);

        Transaction luzAfter = transactions.findByIdAndUserId(luzTxId, userId).orElseThrow();
        assertThat(luzAfter.getDate()).isEqualTo(LocalDate.of(2026, 12, 8));
        assertThat(luzAfter.getAmount()).isEqualByComparingTo("108.99");
        assertThat(luzAfter.getExternalReference()).isEqualTo("20261208002");
        assertThat(luzAfter.getIsReconciled()).isTrue();
        assertThat(luzAfter.getDescription()).isEqualTo("Pagamento de luz");
        assertThat(luzAfter.getRecurringExpectedDate()).isEqualTo(LocalDate.of(2026, 12, 11));

        Transaction netflixAfter =
                active.stream().filter(t -> !t.getId().equals(luzTxId)).findFirst().orElseThrow();
        assertThat(netflixAfter.getDate()).isEqualTo(LocalDate.of(2026, 12, 7));
        assertThat(netflixAfter.getAmount()).isEqualByComparingTo("34.00");
        assertThat(netflixAfter.getExternalReference()).isEqualTo("20261207002");
        assertThat(netflixAfter.getIsReconciled()).isTrue();
        assertThat(netflixAfter.getRecurringTransactionId()).isEqualTo(netflixRuleId);
        assertThat(netflixAfter.getRecurringExpectedDate()).isEqualTo(LocalDate.of(2026, 12, 11));
        assertThat(netflixAfter.getDescription()).isEqualTo("Pagamento Netflix");

        RecurringTransaction netflixRuleAfter =
                recurringRepository.findByIdAndUserId(netflixRuleId, userId).orElseThrow();
        assertThat(netflixRuleAfter.getNextOccurrence()).isEqualTo(LocalDate.of(2027, 1, 11));

        // Balance = 1000.00 - 108.99 - 34.00 = 857.01
        assertThat(accounts.findById(accountId).orElseThrow().getBalance())
                .isEqualByComparingTo("857.01");

        // Undo the import confirmation and verify restoration.
        OperationHistory lastImport =
                historyRepository
                        .findByUserIdOrderByCreatedAtDesc(userId, Pageable.unpaged())
                        .getContent()
                        .stream()
                        .filter(h -> h.getEntityType() == org.openfinance.entity.EntityType.IMPORT)
                        .findFirst()
                        .orElseThrow();
        operationHistoryService.reverse(lastImport.getId(), userId, false);

        Transaction luzUndone = transactions.findByIdAndUserId(luzTxId, userId).orElseThrow();
        assertThat(luzUndone.getAmount()).isEqualByComparingTo("141.09");
        assertThat(luzUndone.getDate()).isEqualTo(LocalDate.of(2026, 12, 11));
        assertThat(luzUndone.getIsReconciled()).isFalse();
        assertThat(luzUndone.getExternalReference()).isNull();

        RecurringTransaction netflixUndone =
                recurringRepository.findByIdAndUserId(netflixRuleId, userId).orElseThrow();
        assertThat(netflixUndone.getNextOccurrence()).isEqualTo(LocalDate.of(2026, 12, 11));
        assertThat(transactions.findActiveByAccountId(accountId)).hasSize(1);
    }

    @Test
    @DisplayName("Manually reconciles missed occurrence (CEMIG) and supports undo")
    void manuallyReconcilesMissedOccurrenceAndSupportsUndo() {
        Long luzRuleId =
                recurringService
                        .createRecurringTransaction(
                                userId,
                                RecurringTransactionRequest.builder()
                                        .accountId(accountId)
                                        .type(TransactionType.EXPENSE)
                                        .amount(new BigDecimal("141.09"))
                                        .currency("BRL")
                                        .description("Pagamento de luz")
                                        .frequency(RecurringFrequency.MONTHLY)
                                        .nextOccurrence(LocalDate.of(2027, 1, 11))
                                        .build())
                        .getId();
        Long luzTxId =
                transactionService
                        .createTransaction(
                                userId,
                                TransactionRequest.builder()
                                        .accountId(accountId)
                                        .type(TransactionType.EXPENSE)
                                        .amount(new BigDecimal("141.09"))
                                        .currency("BRL")
                                        .date(LocalDate.of(2026, 12, 11))
                                        .description("Pagamento de luz")
                                        .recurringTransactionId(luzRuleId)
                                        .recurringExpectedDate(LocalDate.of(2026, 12, 11))
                                        .isReconciled(false)
                                        .build())
                        .getId();
        Long cemigTxId =
                transactionService
                        .createTransaction(
                                userId,
                                TransactionRequest.builder()
                                        .accountId(accountId)
                                        .type(TransactionType.EXPENSE)
                                        .amount(new BigDecimal("108.99"))
                                        .currency("BRL")
                                        .date(LocalDate.of(2026, 12, 8))
                                        .description("PIX QRS CEMIG D08 12")
                                        .payee("PIX QRS CEMIG D08 12")
                                        .isReconciled(false)
                                        .build())
                        .getId();

        // Both counted before reconciling: 1000.00 - 141.09 - 108.99 = 749.92
        assertThat(accounts.findById(accountId).orElseThrow().getBalance())
                .isEqualByComparingTo("749.92");

        var candidates = reconciliationService.findCandidates(userId, luzRuleId, luzTxId);
        assertThat(candidates).extracting("id").containsExactly(cemigTxId);

        reconciliationService.reconcileOccurrence(userId, luzRuleId, luzTxId, cemigTxId);

        // Only reconciled occurrence remains active; balance = 1000.00 - 108.99 = 891.01
        assertThat(transactions.findActiveByAccountId(accountId)).hasSize(1);
        Transaction luzAfter = transactions.findByIdAndUserId(luzTxId, userId).orElseThrow();
        assertThat(luzAfter.getDate()).isEqualTo(LocalDate.of(2026, 12, 8));
        assertThat(luzAfter.getAmount()).isEqualByComparingTo("108.99");
        assertThat(luzAfter.getIsReconciled()).isTrue();
        assertThat(luzAfter.getDescription()).isEqualTo("Pagamento de luz");
        assertThat(luzAfter.getRecurringExpectedDate()).isEqualTo(LocalDate.of(2026, 12, 11));
        assertThat(transactions.findById(cemigTxId).orElseThrow().getIsDeleted()).isTrue();
        assertThat(accounts.findById(accountId).orElseThrow().getBalance())
                .isEqualByComparingTo("891.01");

        // Undo restores both transactions and account balance.
        OperationHistory lastAction =
                historyRepository
                        .findByUserIdOrderByCreatedAtDesc(userId, Pageable.unpaged())
                        .getContent()
                        .stream()
                        .filter(
                                h ->
                                        h.getEntityType()
                                                        == org.openfinance.entity.EntityType
                                                                .TRANSACTION
                                                && h.getEntityId().equals(luzTxId))
                        .findFirst()
                        .orElseThrow();
        operationHistoryService.reverse(lastAction.getId(), userId, false);

        assertThat(transactions.findActiveByAccountId(accountId)).hasSize(2);
        Transaction luzUndone = transactions.findByIdAndUserId(luzTxId, userId).orElseThrow();
        assertThat(luzUndone.getAmount()).isEqualByComparingTo("141.09");
        assertThat(luzUndone.getIsReconciled()).isFalse();
        assertThat(transactions.findByIdAndUserId(cemigTxId, userId).orElseThrow().getIsDeleted())
                .isFalse();
    }

    @Test
    @DisplayName(
            "Reconciles upcoming INCOME occurrence directly without changing balance, with undo")
    void reconcilesUpcomingIncomeOccurrenceDirectlyAndSupportsUndo() {
        Long salaryRuleId =
                recurringService
                        .createRecurringTransaction(
                                userId,
                                RecurringTransactionRequest.builder()
                                        .accountId(accountId)
                                        .type(TransactionType.INCOME)
                                        .amount(new BigDecimal("6200.00"))
                                        .currency("BRL")
                                        .description("recebimento do salário")
                                        .payee("salario")
                                        .frequency(RecurringFrequency.MONTHLY)
                                        .nextOccurrence(LocalDate.of(2026, 12, 9))
                                        .build())
                        .getId();
        Long salaryTxId =
                transactionService
                        .createTransaction(
                                userId,
                                TransactionRequest.builder()
                                        .accountId(accountId)
                                        .type(TransactionType.INCOME)
                                        .amount(new BigDecimal("9989.25"))
                                        .currency("BRL")
                                        .date(LocalDate.of(2026, 12, 4))
                                        .description("REMUNERACAO SALARIO")
                                        .payee("REMUNERACAO SALARIO")
                                        .isReconciled(false)
                                        .build())
                        .getId();

        assertThat(accounts.findById(accountId).orElseThrow().getBalance())
                .isEqualByComparingTo("10989.25");

        var candidates = reconciliationService.findUpcomingCandidates(userId, salaryRuleId);
        assertThat(candidates).extracting("id").containsExactly(salaryTxId);

        reconciliationService.reconcileUpcomingOccurrence(userId, salaryRuleId, salaryTxId);

        assertThat(accounts.findById(accountId).orElseThrow().getBalance())
                .isEqualByComparingTo("10989.25");
        Transaction linked = transactions.findByIdAndUserId(salaryTxId, userId).orElseThrow();
        assertThat(linked.getIsReconciled()).isTrue();
        assertThat(linked.getRecurringTransactionId()).isEqualTo(salaryRuleId);
        assertThat(linked.getRecurringExpectedDate()).isEqualTo(LocalDate.of(2026, 12, 9));
        assertThat(linked.getAmount()).isEqualByComparingTo("9989.25");
        assertThat(linked.getDate()).isEqualTo(LocalDate.of(2026, 12, 4));
        assertThat(linked.getDescription()).isEqualTo("recebimento do salário");

        RecurringTransaction ruleAfter =
                recurringRepository.findByIdAndUserId(salaryRuleId, userId).orElseThrow();
        assertThat(ruleAfter.getNextOccurrence()).isEqualTo(LocalDate.of(2027, 1, 9));

        OperationHistory lastAction =
                historyRepository
                        .findByUserIdOrderByCreatedAtDesc(userId, Pageable.unpaged())
                        .getContent()
                        .stream()
                        .filter(
                                h ->
                                        h.getEntityType()
                                                        == org.openfinance.entity.EntityType
                                                                .RECURRING_TRANSACTION
                                                && h.getEntityId().equals(salaryRuleId))
                        .findFirst()
                        .orElseThrow();
        operationHistoryService.reverse(lastAction.getId(), userId, false);

        Transaction undoneTx = transactions.findByIdAndUserId(salaryTxId, userId).orElseThrow();
        assertThat(undoneTx.getIsReconciled()).isFalse();
        assertThat(undoneTx.getRecurringTransactionId()).isNull();
        assertThat(undoneTx.getDescription()).isEqualTo("REMUNERACAO SALARIO");

        RecurringTransaction ruleUndone =
                recurringRepository.findByIdAndUserId(salaryRuleId, userId).orElseThrow();
        assertThat(ruleUndone.getNextOccurrence()).isEqualTo(LocalDate.of(2026, 12, 9));
    }
}
