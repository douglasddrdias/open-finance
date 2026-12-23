package org.openfinance.service;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;
import org.openfinance.dto.ImportedTransaction;
import org.openfinance.entity.Category;
import org.openfinance.entity.Transaction;
import org.openfinance.entity.TransactionType;
import org.openfinance.repository.CategoryRepository;

/**
 * Shared rules for accent-insensitive text matching and deciding whether an imported transaction
 * should be flagged as pending category confirmation.
 */
public final class PendingCategoryConfirmationHelper {

    private static final Set<String> GENERIC_CATEGORY_NAMES =
            Set.of(
                    "other",
                    "others",
                    "outros",
                    "outro",
                    "outros lancamentos",
                    "autre",
                    "autres",
                    "uncategorized",
                    "sem categoria",
                    "non categorise",
                    "miscellaneous",
                    "misc");

    private static final Set<String> GENERIC_CATEGORY_KEYS =
            Set.of(
                    "category.other",
                    "category.expense.other",
                    "category.income.other",
                    "category.uncategorized");

    private PendingCategoryConfirmationHelper() {}

    /**
     * Normalizes text for Brazilian/international rule matching: strips diacritics (accents),
     * lowercases, trims, and collapses repeated whitespace.
     */
    public static String normalizeForRuleMatch(String value) {
        if (value == null) {
            return "";
        }
        return Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", " ")
                .trim();
    }

    /** Returns {@code true} if the category represents a catch-all / generic "Other" bucket. */
    public static boolean isGenericCategory(Category category) {
        if (category == null) {
            return true;
        }
        if (category.getNameKey() != null
                && GENERIC_CATEGORY_KEYS.contains(
                        category.getNameKey().trim().toLowerCase(Locale.ROOT))) {
            return true;
        }
        return isGenericCategoryName(category.getName());
    }

    public static boolean isGenericCategoryName(String name) {
        if (name == null || name.isBlank()) {
            return true;
        }
        String normalized = normalizeForRuleMatch(name);
        if (GENERIC_CATEGORY_NAMES.contains(normalized)) {
            return true;
        }
        if (normalized.contains(":")) {
            String leaf = normalized.substring(normalized.lastIndexOf(':') + 1).trim();
            return GENERIC_CATEGORY_NAMES.contains(leaf);
        }
        return false;
    }

    /**
     * Determines whether an imported transaction should be persisted with {@code
     * pendingConfirmation = true}.
     *
     * <p>Transactions matched by an explicit user rule ({@code RULE_MATCH:}), transfers, opening
     * balances, and split transactions are never flagged automatically. Any other imported
     * transaction that remains uncategorized or falls into a generic "Other" category is flagged.
     */
    public static boolean shouldFlagForConfirmation(
            Transaction transaction,
            ImportedTransaction importedTx,
            CategoryRepository categoryRepository) {
        if (transaction == null || importedTx == null) {
            return false;
        }
        if (transaction.getType() == TransactionType.TRANSFER
                || importedTx.isSplitTransaction()
                || importedTx.isOpeningBalance()) {
            return false;
        }
        boolean matchedByUserRule =
                importedTx.getValidationErrors() != null
                        && importedTx.getValidationErrors().stream()
                                .anyMatch(err -> err != null && err.startsWith("RULE_MATCH:"));
        if (matchedByUserRule) {
            return false;
        }
        Long categoryId = transaction.getCategoryId();
        if (categoryId == null) {
            return true;
        }
        return categoryRepository
                .findById(categoryId)
                .map(PendingCategoryConfirmationHelper::isGenericCategory)
                .orElse(true);
    }
}
