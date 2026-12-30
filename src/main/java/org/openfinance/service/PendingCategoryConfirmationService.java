package org.openfinance.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.openfinance.dto.CategoryConfirmationRequest;
import org.openfinance.dto.CategoryConfirmationRequest.CreateRuleOption;
import org.openfinance.dto.CategoryConfirmationRequest.MatchMode;
import org.openfinance.dto.CategoryConfirmationResponse;
import org.openfinance.dto.TransactionRuleRequest;
import org.openfinance.dto.TransactionRuleResponse;
import org.openfinance.entity.Category;
import org.openfinance.entity.RuleActionType;
import org.openfinance.entity.RuleConditionField;
import org.openfinance.entity.RuleConditionOperator;
import org.openfinance.entity.Transaction;
import org.openfinance.exception.CategoryNotFoundException;
import org.openfinance.repository.CategoryRepository;
import org.openfinance.repository.TransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Confirms transactions flagged as pending category confirmation and optionally creates a reusable
 * {@link org.openfinance.entity.TransactionRule} ({@code EQUALS} or {@code CONTAINS}) that can also
 * be applied immediately to remaining pending items.
 */
@Service
@Transactional
@RequiredArgsConstructor
@Slf4j
public class PendingCategoryConfirmationService {

    private static final int EXACT_RULE_DEFAULT_PRIORITY = 10;
    private static final int CONTAINS_RULE_DEFAULT_PRIORITY = 50;

    private final TransactionRepository transactionRepository;
    private final CategoryRepository categoryRepository;
    private final TransactionRuleService transactionRuleService;

    public CategoryConfirmationResponse confirmCategories(
            Long userId, CategoryConfirmationRequest request) {
        Category targetCategory = null;
        if (request.getCategoryId() != null) {
            targetCategory =
                    categoryRepository
                            .findByIdAndUserId(request.getCategoryId(), userId)
                            .orElseThrow(
                                    () -> new CategoryNotFoundException(request.getCategoryId()));
        }

        List<Transaction> selected =
                transactionRepository.findByUserIdAndIdInAndIsDeletedFalse(
                        userId, request.getTransactionIds());
        Set<Long> confirmedIds = new HashSet<>();
        for (Transaction tx : selected) {
            if (targetCategory != null) {
                tx.setCategoryId(targetCategory.getId());
            }
            tx.setPendingConfirmation(false);
            confirmedIds.add(tx.getId());
        }
        if (!selected.isEmpty()) {
            transactionRepository.saveAll(selected);
        }

        Long createdRuleId = null;
        String createdRuleName = null;
        int autoConfirmedCount = 0;

        CreateRuleOption ruleOption = request.getCreateRule();
        if (ruleOption != null) {
            Category ruleCategory = targetCategory;
            if (ruleCategory == null
                    && !selected.isEmpty()
                    && selected.getFirst().getCategoryId() != null) {
                ruleCategory =
                        categoryRepository
                                .findByIdAndUserId(selected.getFirst().getCategoryId(), userId)
                                .orElse(null);
            }
            if (ruleCategory == null) {
                throw new IllegalArgumentException(
                        "A target category is required when creating a categorization rule");
            }

            String categoryPath = buildCategoryPath(ruleCategory, userId);
            TransactionRuleResponse createdRule =
                    createMappingRule(userId, ruleOption, categoryPath);
            createdRuleId = createdRule.getId();
            createdRuleName = createdRule.getName();

            if (ruleOption.isApplyToOtherPending()) {
                autoConfirmedCount =
                        applyRuleToOtherPending(
                                userId, ruleOption, ruleCategory.getId(), confirmedIds);
            }
        }

        log.info(
                "Confirmed {} pending transactions for user {} (autoConfirmedByRule={}, createdRuleId={})",
                selected.size(),
                userId,
                autoConfirmedCount,
                createdRuleId);

        return CategoryConfirmationResponse.builder()
                .confirmedCount(selected.size())
                .autoConfirmedByRuleCount(autoConfirmedCount)
                .createdRuleId(createdRuleId)
                .createdRuleName(createdRuleName)
                .build();
    }

    private TransactionRuleResponse createMappingRule(
            Long userId, CreateRuleOption option, String categoryPath) {
        String matchText = option.getMatchText().trim();
        boolean exact = option.getMode() == MatchMode.EXACT;
        String ruleName =
                option.getRuleName() != null && !option.getRuleName().isBlank()
                        ? option.getRuleName().trim()
                        : buildDefaultRuleName(matchText, categoryPath);

        TransactionRuleRequest.ConditionRequest condition =
                TransactionRuleRequest.ConditionRequest.builder()
                        .field(exact ? RuleConditionField.PAYEE : RuleConditionField.DESCRIPTION)
                        .operator(
                                exact
                                        ? RuleConditionOperator.EQUALS
                                        : RuleConditionOperator.CONTAINS)
                        .value(matchText)
                        .sortOrder(0)
                        .build();

        TransactionRuleRequest.ActionRequest action =
                TransactionRuleRequest.ActionRequest.builder()
                        .actionType(RuleActionType.SET_CATEGORY)
                        .actionValue(categoryPath)
                        .sortOrder(0)
                        .build();

        TransactionRuleRequest ruleRequest =
                TransactionRuleRequest.builder()
                        .name(ruleName)
                        .priority(
                                exact
                                        ? EXACT_RULE_DEFAULT_PRIORITY
                                        : CONTAINS_RULE_DEFAULT_PRIORITY)
                        .isEnabled(true)
                        .conditionMatch("AND")
                        .conditions(List.of(condition))
                        .actions(List.of(action))
                        .build();

        return transactionRuleService.createRule(userId, ruleRequest);
    }

    private int applyRuleToOtherPending(
            Long userId, CreateRuleOption option, Long targetCategoryId, Set<Long> alreadyHandled) {
        List<Transaction> remainingPending =
                transactionRepository.findByUserIdAndPendingConfirmationTrueAndIsDeletedFalse(
                        userId);
        if (remainingPending.isEmpty()) {
            return 0;
        }
        String expected =
                PendingCategoryConfirmationHelper.normalizeForRuleMatch(option.getMatchText());
        boolean exact = option.getMode() == MatchMode.EXACT;
        List<Transaction> matched = new ArrayList<>();

        for (Transaction candidate : remainingPending) {
            if (alreadyHandled.contains(candidate.getId())) {
                continue;
            }
            if (matchesTransaction(candidate, expected, exact)) {
                candidate.setCategoryId(targetCategoryId);
                candidate.setPendingConfirmation(false);
                matched.add(candidate);
            }
        }
        if (!matched.isEmpty()) {
            transactionRepository.saveAll(matched);
        }
        return matched.size();
    }

    private boolean matchesTransaction(Transaction candidate, String expected, boolean exact) {
        String payeeNorm =
                PendingCategoryConfirmationHelper.normalizeForRuleMatch(candidate.getPayee());
        String descNorm =
                PendingCategoryConfirmationHelper.normalizeForRuleMatch(candidate.getDescription());
        if (exact) {
            return (!payeeNorm.isEmpty() && payeeNorm.equals(expected))
                    || (!descNorm.isEmpty() && descNorm.equals(expected));
        }
        String combined =
                PendingCategoryConfirmationHelper.normalizeForRuleMatch(
                        (candidate.getPayee() == null ? "" : candidate.getPayee())
                                + " "
                                + (candidate.getDescription() == null
                                        ? ""
                                        : candidate.getDescription())
                                + " "
                                + (candidate.getNotes() == null ? "" : candidate.getNotes()));
        return !expected.isEmpty() && combined.contains(expected);
    }

    private String buildCategoryPath(Category category, Long userId) {
        List<Category> all = categoryRepository.findByUserId(userId);
        Map<Long, Category> byId = new HashMap<>();
        for (Category item : all) {
            if (item.getId() != null) {
                byId.put(item.getId(), item);
            }
        }
        List<String> segments = new ArrayList<>();
        Set<Long> visited = new HashSet<>();
        Category current = category;
        while (current != null && visited.add(current.getId())) {
            segments.add(current.getName());
            current = current.getParentId() != null ? byId.get(current.getParentId()) : null;
        }
        Collections.reverse(segments);
        return String.join(":", segments);
    }

    private String buildDefaultRuleName(String matchText, String categoryPath) {
        String candidate = matchText + " -> " + categoryPath;
        return candidate.length() <= 100 ? candidate : candidate.substring(0, 100);
    }
}
