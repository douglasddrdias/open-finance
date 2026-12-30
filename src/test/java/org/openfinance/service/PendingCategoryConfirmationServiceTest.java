package org.openfinance.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.openfinance.config.BusinessRulesProperties;
import org.openfinance.config.ImportProperties;
import org.openfinance.config.LocalizationConfig;
import org.openfinance.dto.CategoryConfirmationRequest;
import org.openfinance.dto.CategoryConfirmationResponse;
import org.openfinance.dto.ImportedTransaction;
import org.openfinance.dto.NotificationResponse;
import org.openfinance.dto.TransactionRuleRequest;
import org.openfinance.dto.TransactionRuleResponse;
import org.openfinance.entity.Category;
import org.openfinance.entity.RuleActionType;
import org.openfinance.entity.RuleConditionField;
import org.openfinance.entity.RuleConditionOperator;
import org.openfinance.entity.Transaction;
import org.openfinance.entity.TransactionRule;
import org.openfinance.entity.TransactionRuleAction;
import org.openfinance.entity.TransactionRuleCondition;
import org.openfinance.entity.TransactionType;
import org.openfinance.mapper.TransactionRuleMapper;
import org.openfinance.repository.AccountRepository;
import org.openfinance.repository.AssetRepository;
import org.openfinance.repository.CategoryRepository;
import org.openfinance.repository.ExchangeRateRepository;
import org.openfinance.repository.TransactionRepository;
import org.openfinance.repository.TransactionRuleRepository;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.mock.web.MockMultipartFile;

class PendingCategoryConfirmationServiceTest {

    @Test
    @DisplayName(
            "Rule matching is accent-insensitive and prefers EQUALS over CONTAINS at equal priority")
    void ruleEngineMatchesAccentInsensitiveAndPrefersExactOverContains() {
        TransactionRuleRepository ruleRepo = mock(TransactionRuleRepository.class);
        OperationHistoryService historyService = mock(OperationHistoryService.class);
        TransactionRuleMapper mapper = mock(TransactionRuleMapper.class);
        TransactionRuleServiceImpl ruleService =
                new TransactionRuleServiceImpl(ruleRepo, historyService, mapper);

        TransactionRule containsRule =
                TransactionRule.builder()
                        .id(1L)
                        .userId(1L)
                        .name("Generic Drogaria")
                        .priority(10)
                        .isEnabled(true)
                        .conditionMatch("AND")
                        .conditions(
                                List.of(
                                        TransactionRuleCondition.builder()
                                                .field(RuleConditionField.DESCRIPTION)
                                                .operator(RuleConditionOperator.CONTAINS)
                                                .value("Drogaria")
                                                .build()))
                        .actions(
                                List.of(
                                        TransactionRuleAction.builder()
                                                .actionType(RuleActionType.SET_CATEGORY)
                                                .actionValue("Saúde:Farmácia Geral")
                                                .build()))
                        .build();

        TransactionRule exactRule =
                TransactionRule.builder()
                        .id(2L)
                        .userId(1L)
                        .name("Drogaria Araújo Exata")
                        .priority(10)
                        .isEnabled(true)
                        .conditionMatch("AND")
                        .conditions(
                                List.of(
                                        TransactionRuleCondition.builder()
                                                .field(RuleConditionField.PAYEE)
                                                .operator(RuleConditionOperator.EQUALS)
                                                .value("Drogaria Araújo")
                                                .build()))
                        .actions(
                                List.of(
                                        TransactionRuleAction.builder()
                                                .actionType(RuleActionType.SET_CATEGORY)
                                                .actionValue("Saúde:Medicamentos")
                                                .build()))
                        .build();

        // Return CONTAINS rule first to prove specificity tie-breaking chooses EQUALS first.
        when(ruleRepo.findByUserIdAndIsEnabledTrueOrderByPriorityAscCreatedAtAsc(1L))
                .thenReturn(List.of(containsRule, exactRule));

        ImportedTransaction exactTx =
                ImportedTransaction.builder()
                        .payee("DROGARIA ARAUJO")
                        .amount(new BigDecimal("-42.90"))
                        .transactionDate(LocalDate.of(2025, 11, 10))
                        .build();

        ImportedTransaction containsTx =
                ImportedTransaction.builder()
                        .payee("DROGARIA SAO PAULO FILIAL 12")
                        .amount(new BigDecimal("-18.50"))
                        .transactionDate(LocalDate.of(2025, 11, 11))
                        .build();

        Set<Integer> matched = ruleService.applyRules(List.of(exactTx, containsTx), 1L);

        assertThat(matched).containsExactlyInAnyOrder(0, 1);
        assertThat(exactTx.getCategory()).isEqualTo("Saúde:Medicamentos");
        assertThat(containsTx.getCategory()).isEqualTo("Saúde:Farmácia Geral");
    }

    @Test
    @DisplayName(
            "Flags uncategorized or generic 'Other' imports as pending confirmation, unless rule-matched")
    void flagsPendingConfirmationCorrectly() {
        CategoryRepository categoryRepo = mock(CategoryRepository.class);
        Category otherCategory =
                Category.builder().id(99L).name("Outros").nameKey("category.other").build();
        Category healthCategory = Category.builder().id(50L).name("Medicamentos").build();
        when(categoryRepo.findById(99L)).thenReturn(Optional.of(otherCategory));
        when(categoryRepo.findById(50L)).thenReturn(Optional.of(healthCategory));

        Transaction uncategorized =
                Transaction.builder().type(TransactionType.EXPENSE).categoryId(null).build();
        Transaction genericOther =
                Transaction.builder().type(TransactionType.EXPENSE).categoryId(99L).build();
        Transaction specific =
                Transaction.builder().type(TransactionType.EXPENSE).categoryId(50L).build();
        Transaction transfer =
                Transaction.builder().type(TransactionType.TRANSFER).categoryId(null).build();

        ImportedTransaction unmatched = ImportedTransaction.builder().build();
        ImportedTransaction ruleMatched = ImportedTransaction.builder().build();
        ruleMatched.addValidationError("RULE_MATCH: Rule 'Drogaria' matched");

        assertThat(
                        PendingCategoryConfirmationHelper.shouldFlagForConfirmation(
                                uncategorized, unmatched, categoryRepo))
                .isTrue();
        assertThat(
                        PendingCategoryConfirmationHelper.shouldFlagForConfirmation(
                                genericOther, unmatched, categoryRepo))
                .isTrue();
        assertThat(
                        PendingCategoryConfirmationHelper.shouldFlagForConfirmation(
                                specific, unmatched, categoryRepo))
                .isFalse();
        assertThat(
                        PendingCategoryConfirmationHelper.shouldFlagForConfirmation(
                                transfer, unmatched, categoryRepo))
                .isFalse();
        assertThat(
                        PendingCategoryConfirmationHelper.shouldFlagForConfirmation(
                                genericOther, ruleMatched, categoryRepo))
                .isFalse();
    }

    @Test
    @DisplayName(
            "Confirms category, creates hierarchical CONTAINS rule, and auto-confirms matching pending rows")
    void confirmsCategoryCreatesRuleAndAppliesToOtherPending() {
        TransactionRepository txRepo = mock(TransactionRepository.class);
        CategoryRepository catRepo = mock(CategoryRepository.class);
        TransactionRuleService ruleService = mock(TransactionRuleService.class);

        PendingCategoryConfirmationService service =
                new PendingCategoryConfirmationService(txRepo, catRepo, ruleService);

        Category parentHealth = Category.builder().id(10L).name("Saúde").build();
        Category childMeds = Category.builder().id(20L).parentId(10L).name("Medicamentos").build();
        when(catRepo.findByIdAndUserId(20L, 7L)).thenReturn(Optional.of(childMeds));
        when(catRepo.findByUserId(7L)).thenReturn(List.of(parentHealth, childMeds));

        Transaction selectedTx =
                Transaction.builder()
                        .id(100L)
                        .userId(7L)
                        .payee("DROGARIA ARAUJO")
                        .description("DROGARIA ARAUJO BH")
                        .pendingConfirmation(true)
                        .build();
        Transaction otherMatchingTx =
                Transaction.builder()
                        .id(101L)
                        .userId(7L)
                        .payee("DROGARIA PACHECO")
                        .description("DROGARIA PACHECO CENTRO")
                        .pendingConfirmation(true)
                        .build();
        Transaction otherUnrelatedTx =
                Transaction.builder()
                        .id(102L)
                        .userId(7L)
                        .payee("PADARIA REAL")
                        .description("PADARIA REAL")
                        .pendingConfirmation(true)
                        .build();

        when(txRepo.findByUserIdAndIdInAndIsDeletedFalse(7L, List.of(100L)))
                .thenReturn(List.of(selectedTx));
        when(txRepo.findByUserIdAndPendingConfirmationTrueAndIsDeletedFalse(7L))
                .thenReturn(List.of(otherMatchingTx, otherUnrelatedTx));
        when(ruleService.createRule(eq(7L), any(TransactionRuleRequest.class)))
                .thenReturn(
                        TransactionRuleResponse.builder()
                                .id(55L)
                                .name("Drogaria -> Saúde:Medicamentos")
                                .build());

        CategoryConfirmationRequest request =
                CategoryConfirmationRequest.builder()
                        .transactionIds(List.of(100L))
                        .categoryId(20L)
                        .createRule(
                                CategoryConfirmationRequest.CreateRuleOption.builder()
                                        .mode(CategoryConfirmationRequest.MatchMode.CONTAINS)
                                        .matchText("Drogaria")
                                        .applyToOtherPending(true)
                                        .build())
                        .build();

        CategoryConfirmationResponse response = service.confirmCategories(7L, request);

        assertThat(response.getConfirmedCount()).isEqualTo(1);
        assertThat(response.getAutoConfirmedByRuleCount()).isEqualTo(1);
        assertThat(response.getCreatedRuleId()).isEqualTo(55L);
        assertThat(selectedTx.getCategoryId()).isEqualTo(20L);
        assertThat(selectedTx.isPendingConfirmation()).isFalse();
        assertThat(otherMatchingTx.getCategoryId()).isEqualTo(20L);
        assertThat(otherMatchingTx.isPendingConfirmation()).isFalse();
        assertThat(otherUnrelatedTx.isPendingConfirmation()).isTrue();

        ArgumentCaptor<TransactionRuleRequest> ruleCaptor =
                ArgumentCaptor.forClass(TransactionRuleRequest.class);
        verify(ruleService).createRule(eq(7L), ruleCaptor.capture());
        assertThat(ruleCaptor.getValue().getActions().getFirst().getActionValue())
                .isEqualTo("Saúde:Medicamentos");
        assertThat(ruleCaptor.getValue().getConditions().getFirst().getOperator())
                .isEqualTo(RuleConditionOperator.CONTAINS);
    }

    @Test
    @DisplayName(
            "NotificationService emits PENDING_CATEGORY_CONFIRMATION starting at 1 pending item")
    void notificationServiceEmitsAlertForSinglePendingTransaction() {
        AssetRepository assets = mock(AssetRepository.class);
        TransactionRepository transactions = mock(TransactionRepository.class);
        AccountRepository accounts = mock(AccountRepository.class);
        ExchangeRateRepository rates = mock(ExchangeRateRepository.class);

        when(assets.countAssetsNeedingPriceRefresh(eq(1L), any())).thenReturn(0);
        when(transactions.countByUserIdAndPendingConfirmationTrueAndIsDeletedFalse(1L))
                .thenReturn(1L);
        when(transactions.countByUserIdAndCategoryIdIsNullAndIsDeletedFalse(1L)).thenReturn(1L);
        when(transactions.countByUserIdAndPayeeIsNullAndIsDeletedFalse(1L)).thenReturn(0L);
        when(accounts.findByUserIdAndIsActive(1L, true)).thenReturn(List.of());
        when(rates.findLatestRateDate()).thenReturn(Optional.of(LocalDate.now()));

        NotificationService notificationService =
                new NotificationService(
                        assets,
                        transactions,
                        accounts,
                        rates,
                        new LocalizationConfig().messageSource(),
                        new BusinessRulesProperties());

        Locale previous = LocaleContextHolder.getLocale();
        try {
            LocaleContextHolder.setLocale(LocalizationConfig.PORTUGUESE);
            List<NotificationResponse> notifications = notificationService.getNotifications(1L);
            assertThat(notifications)
                    .anySatisfy(
                            n -> {
                                assertThat(n.getType())
                                        .isEqualTo(
                                                NotificationResponse.NotificationType
                                                        .PENDING_CATEGORY_CONFIRMATION);
                                assertThat(n.getCount()).isEqualTo(1);
                                assertThat(n.getActionUrl())
                                        .isEqualTo("/transactions?pendingConfirmation=true");
                                assertThat(n.getTitle())
                                        .isEqualTo("Confirmação de categoria pendente");
                            });
        } finally {
            LocaleContextHolder.setLocale(previous);
        }
    }

    @Test
    @DisplayName("FileValidationService accepts real PDF headers and rejects spoofed executables")
    void validatesPdfHeaderAndRejectsSpoofedFiles() {
        FileValidationService validator =
                new FileValidationService(
                        ".qif,.ofx,.qfx,.csv,.json,.pdf", "10MB", new ImportProperties());

        MockMultipartFile validPdf =
                new MockMultipartFile(
                        "file",
                        "fatura-bb.pdf",
                        "application/pdf",
                        "%PDF-1.7\n%binary content".getBytes(StandardCharsets.ISO_8859_1));
        assertThat(validator.validate(validPdf).isValid()).isTrue();
        assertThat(validator.validate(validPdf).getDetectedFormat()).isEqualTo("pdf");

        MockMultipartFile spoofedPdf =
                new MockMultipartFile(
                        "file",
                        "evil.pdf",
                        "application/pdf",
                        "MZ\u0090\u0000not a pdf".getBytes(StandardCharsets.ISO_8859_1));
        assertThat(validator.validate(spoofedPdf).isValid()).isFalse();
    }
}
