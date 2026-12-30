package org.openfinance.service;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.openfinance.dto.InstallmentCommitmentMonthResponse;
import org.openfinance.dto.ProjectedInstallmentResponse;
import org.openfinance.entity.Account;
import org.openfinance.entity.Category;
import org.openfinance.entity.CreditCardStatement;
import org.openfinance.entity.Transaction;
import org.openfinance.entity.TransactionType;
import org.openfinance.repository.CategoryRepository;
import org.openfinance.repository.CreditCardStatementRepository;
import org.openfinance.repository.TransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class CreditCardInstallmentProjectionServiceImpl
        implements CreditCardInstallmentProjectionService {

    private static final int MAX_PROJECTION_MONTHS = 36;
    private static final Pattern PARCEL_SUFFIX_PATTERN =
            Pattern.compile("(?i)\\b(?:parc(?:ela)?\\s*)?\\d{1,2}\\s*(?:/|de)\\s*\\d{1,2}\\b");

    private final TransactionRepository transactionRepository;
    private final CreditCardStatementRepository statementRepository;
    private final CategoryRepository categoryRepository;

    @Override
    public List<ProjectedInstallmentResponse> projectForMonth(
            Long userId, Account cardAccount, YearMonth targetMonth) {
        List<ProjectedInstallmentResponse> all = buildAllProjections(userId, cardAccount);
        String targetKey = targetMonth.toString();
        return all.stream()
                .filter(item -> targetKey.equals(item.getReferenceMonth()))
                .sorted(
                        Comparator.comparing(
                                        ProjectedInstallmentResponse::getPayee,
                                        Comparator.nullsLast(String::compareToIgnoreCase))
                                .thenComparingInt(
                                        ProjectedInstallmentResponse::getInstallmentNumber))
                .toList();
    }

    @Override
    public Map<YearMonth, List<ProjectedInstallmentResponse>> projectFutureByMonth(
            Long userId, Account cardAccount, YearMonth afterMonth, int monthsAhead) {
        int horizon = Math.max(1, Math.min(monthsAhead, MAX_PROJECTION_MONTHS));
        YearMonth endMonth = afterMonth.plusMonths(horizon);
        Map<YearMonth, List<ProjectedInstallmentResponse>> byMonth = new LinkedHashMap<>();
        for (int i = 1; i <= horizon; i++) {
            byMonth.put(afterMonth.plusMonths(i), new ArrayList<>());
        }
        for (ProjectedInstallmentResponse item : buildAllProjections(userId, cardAccount)) {
            YearMonth ym = YearMonth.parse(item.getReferenceMonth());
            if (ym.isAfter(afterMonth) && !ym.isAfter(endMonth)) {
                byMonth.computeIfAbsent(ym, ignored -> new ArrayList<>()).add(item);
            }
        }
        return byMonth;
    }

    @Override
    public BigDecimal calculateCommittedFutureInstallments(
            Long userId, Account cardAccount, YearMonth currentCycleMonth) {
        BigDecimal total = BigDecimal.ZERO;
        for (ProjectedInstallmentResponse item : buildAllProjections(userId, cardAccount)) {
            YearMonth ym = YearMonth.parse(item.getReferenceMonth());
            if (ym.isAfter(currentCycleMonth) && item.getAmount() != null) {
                total = total.add(item.getAmount());
            }
        }
        return total;
    }

    @Override
    public List<InstallmentCommitmentMonthResponse> getMonthlyCommitments(
            Long userId, Account cardAccount, YearMonth startMonth, int monthsAhead) {
        int horizon = Math.max(1, Math.min(monthsAhead, MAX_PROJECTION_MONTHS));
        Map<YearMonth, List<ProjectedInstallmentResponse>> grouped =
                projectFutureByMonth(userId, cardAccount, startMonth.minusMonths(1), horizon);
        List<InstallmentCommitmentMonthResponse> result = new ArrayList<>();
        for (Map.Entry<YearMonth, List<ProjectedInstallmentResponse>> entry : grouped.entrySet()) {
            BigDecimal sum =
                    entry.getValue().stream()
                            .map(ProjectedInstallmentResponse::getAmount)
                            .filter(Objects::nonNull)
                            .reduce(BigDecimal.ZERO, BigDecimal::add);
            result.add(
                    InstallmentCommitmentMonthResponse.builder()
                            .referenceMonth(entry.getKey().toString())
                            .totalAmount(sum)
                            .installmentCount(entry.getValue().size())
                            .build());
        }
        return result;
    }

    private List<ProjectedInstallmentResponse> buildAllProjections(
            Long userId, Account cardAccount) {
        List<Transaction> installmentTxs =
                transactionRepository.findInstallmentTransactionsForAccount(
                        userId, cardAccount.getId());
        if (installmentTxs.isEmpty()) {
            return List.of();
        }

        Map<Long, YearMonth> statementMonthsById = new HashMap<>();
        for (CreditCardStatement statement :
                statementRepository.findByUserIdAndAccountIdOrderByReferenceMonthDesc(
                        userId, cardAccount.getId())) {
            statementMonthsById.put(
                    statement.getId(), YearMonth.parse(statement.getReferenceMonth()));
        }

        Map<Long, String> categoryNamesById = new HashMap<>();
        for (Category category : categoryRepository.findByUserId(userId)) {
            categoryNamesById.put(category.getId(), category.getName());
        }

        Map<String, List<Transaction>> groups = new LinkedHashMap<>();
        for (Transaction tx : installmentTxs) {
            if (tx.getType() != TransactionType.EXPENSE) {
                continue;
            }
            if (tx.getInstallmentNumber() == null
                    || tx.getInstallmentTotal() == null
                    || tx.getInstallmentNumber() < 1
                    || tx.getInstallmentTotal() <= 1
                    || tx.getInstallmentNumber() > tx.getInstallmentTotal()) {
                continue;
            }
            String groupKey = resolveGroupKey(tx);
            groups.computeIfAbsent(groupKey, ignored -> new ArrayList<>()).add(tx);
        }

        List<ProjectedInstallmentResponse> projected = new ArrayList<>();
        for (Map.Entry<String, List<Transaction>> entry : groups.entrySet()) {
            List<Transaction> groupTxs = entry.getValue();
            Transaction latest =
                    groupTxs.stream()
                            .max(
                                    Comparator.comparingInt(Transaction::getInstallmentNumber)
                                            .thenComparing(Transaction::getDate))
                            .orElse(null);
            if (latest == null) {
                continue;
            }
            int total = latest.getInstallmentTotal();
            int current = latest.getInstallmentNumber();
            if (current >= total) {
                continue;
            }

            YearMonth latestMonth =
                    resolveTransactionMonth(latest, cardAccount, statementMonthsById);
            java.util.Set<Integer> existingNumbers = new java.util.HashSet<>();
            for (Transaction tx : groupTxs) {
                existingNumbers.add(tx.getInstallmentNumber());
            }

            String categoryName =
                    latest.getCategoryId() != null
                            ? categoryNamesById.get(latest.getCategoryId())
                            : null;

            for (int nextNumber = current + 1; nextNumber <= total; nextNumber++) {
                if (existingNumbers.contains(nextNumber)) {
                    continue;
                }
                int monthsOffset = nextNumber - current;
                if (monthsOffset > MAX_PROJECTION_MONTHS) {
                    break;
                }
                YearMonth futureMonth = latestMonth.plusMonths(monthsOffset);
                projected.add(
                        ProjectedInstallmentResponse.builder()
                                .sourceTransactionId(latest.getId())
                                .installmentGroupId(entry.getKey())
                                .referenceMonth(futureMonth.toString())
                                .originalPurchaseDate(latest.getDate())
                                .payee(latest.getPayee())
                                .description(latest.getDescription())
                                .categoryName(categoryName)
                                .amount(latest.getBalanceAmount())
                                .currency(cardAccount.getCurrency())
                                .installmentNumber(nextNumber)
                                .installmentTotal(total)
                                .tags(latest.getTags())
                                .build());
            }
        }
        return projected;
    }

    private YearMonth resolveTransactionMonth(
            Transaction tx, Account cardAccount, Map<Long, YearMonth> statementMonthsById) {
        if (tx.getStatementId() != null && statementMonthsById.containsKey(tx.getStatementId())) {
            return statementMonthsById.get(tx.getStatementId());
        }
        return CreditCardCycleCalculator.referenceMonthForDate(
                tx.getDate(),
                cardAccount.getStatementClosingDay(),
                cardAccount.getStatementDueDay());
    }

    private String resolveGroupKey(Transaction tx) {
        if (tx.getInstallmentGroupId() != null && !tx.getInstallmentGroupId().isBlank()) {
            return tx.getInstallmentGroupId().trim();
        }
        String label =
                tx.getPayee() != null && !tx.getPayee().isBlank()
                        ? tx.getPayee()
                        : (tx.getDescription() != null ? tx.getDescription() : "installment");
        String normalized = normalizeMerchant(label);
        BigDecimal amount =
                tx.getBalanceAmount() != null
                        ? tx.getBalanceAmount().stripTrailingZeros()
                        : BigDecimal.ZERO;
        return normalized + "|" + tx.getInstallmentTotal() + "|" + amount.toPlainString();
    }

    static String normalizeMerchant(String raw) {
        if (raw == null) {
            return "";
        }
        String stripped = PARCEL_SUFFIX_PATTERN.matcher(raw).replaceAll(" ");
        String ascii =
                Normalizer.normalize(stripped, Normalizer.Form.NFD)
                        .replaceAll("\\p{M}+", "")
                        .toLowerCase(Locale.ROOT)
                        .replaceAll("[^a-z0-9]+", " ")
                        .trim();
        return ascii;
    }
}
