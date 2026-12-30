package org.openfinance.service;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.openfinance.dto.ImportedTransaction;
import org.openfinance.dto.ImportedTransaction.RecurringCandidate;
import org.openfinance.dto.ImportedTransaction.RecurringMatch;
import org.openfinance.dto.ImportedTransaction.RecurringMatchAction;
import org.openfinance.dto.ImportedTransaction.RecurringMatchKind;
import org.openfinance.entity.RecurringTransaction;
import org.openfinance.entity.Transaction;
import org.openfinance.entity.TransactionType;
import org.openfinance.repository.CurrencyRepository;
import org.openfinance.repository.NetWorthRepository;
import org.openfinance.repository.RecurringTransactionRepository;
import org.openfinance.repository.TransactionRepository;
import org.openfinance.util.ReportingClock;

/**
 * Matches imported bank statement entries to existing unreconciled recurring occurrences and
 * upcoming scheduled occurrences within each rule's configured date tolerance window.
 *
 * <p>Amount variation is unrestricted so variable bills (utilities, internet, etc.) remain linkable
 * as candidates. Automatic linking only fires when the candidate has an exact amount match or a
 * meaningful text/payee match.
 */
final class ImportedRecurringMatcher {
    private static final int DEFAULT_DATE_TOLERANCE_DAYS = 5;
    private static final int MIN_TOKEN_LENGTH = 4;
    private static final double SIMILARITY_THRESHOLD = 0.85;

    private static final Set<String> STOP_WORDS =
            Set.of(
                    "pagamento",
                    "pagto",
                    "conta",
                    "para",
                    "fatura",
                    "debito",
                    "credito",
                    "mensal",
                    "mensalidade",
                    "parcela",
                    "transf",
                    "transferencia",
                    "compra",
                    "valor",
                    "taxa",
                    "boleto",
                    "payment",
                    "bill",
                    "account",
                    "from",
                    "with",
                    "monthly",
                    "paiement",
                    "facture",
                    "compte",
                    "pour");

    private ImportedRecurringMatcher() {}

    static String candidateKey(RecurringCandidate candidate) {
        return candidateKey(
                candidate.getKind(),
                candidate.getTransactionId(),
                candidate.getRecurringTransactionId(),
                candidate.getExpectedDate());
    }

    static String matchKey(RecurringMatch match) {
        return candidateKey(
                match.getKind(),
                match.getTransactionId(),
                match.getRecurringTransactionId(),
                match.getExpectedDate());
    }

    static String candidateKey(
            RecurringMatchKind kind,
            Long transactionId,
            Long recurringTransactionId,
            LocalDate expectedDate) {
        if (kind == RecurringMatchKind.EXISTING_OCCURRENCE && transactionId != null) {
            return "TX:" + transactionId;
        }
        return "REC:" + recurringTransactionId + ":" + expectedDate;
    }

    static void match(
            List<ImportedTransaction> transactions,
            Map<String, Long> accountScopes,
            Long defaultAccountId,
            Long userId,
            TransactionRepository transactionRepository,
            RecurringTransactionRepository recurringTransactionRepository) {
        if (recurringTransactionRepository == null
                || transactionRepository == null
                || transactions == null
                || transactions.isEmpty()) {
            return;
        }

        Map<Long, AccountPool> pools = new HashMap<>();
        for (ImportedTransaction row : transactions) {
            row.setRecurringCandidates(new ArrayList<>());
            if (!isEligibleRow(row)) {
                if (row.getRecurringMatch() != null
                        && row.getRecurringMatch().getAction() == RecurringMatchAction.LINK) {
                    row.setRecurringMatch(null);
                }
                continue;
            }
            Long targetAccountId = resolveAccountId(row, accountScopes, defaultAccountId);
            if (targetAccountId == null) {
                continue;
            }
            AccountPool pool =
                    pools.computeIfAbsent(
                            targetAccountId,
                            id ->
                                    loadAccountPool(
                                            userId,
                                            id,
                                            transactionRepository,
                                            recurringTransactionRepository));
            List<ScoredCandidate> scored = buildCandidates(row, pool);
            row.setRecurringCandidates(
                    scored.stream().map(ScoredCandidate::candidate).collect(Collectors.toList()));
        }

        Set<String> claimed = new HashSet<>();

        // Pass 1: preserve explicit user selections from a saved review and reserve their keys.
        for (ImportedTransaction row : transactions) {
            RecurringMatch existing = row.getRecurringMatch();
            if (existing == null || existing.getAction() == RecurringMatchAction.IMPORT_NEW) {
                continue;
            }
            if (!isEligibleRow(row)) {
                row.setRecurringMatch(null);
                continue;
            }
            String key = matchKey(existing);
            RecurringCandidate matched =
                    row.getRecurringCandidates().stream()
                            .filter(c -> candidateKey(c).equals(key))
                            .findFirst()
                            .orElse(null);
            if (matched != null && claimed.add(key)) {
                row.setRecurringMatch(
                        toMatch(matched, existing.isAutoMatched(), RecurringMatchAction.LINK));
            } else {
                row.setRecurringMatch(null);
            }
        }

        // Pass 2: auto-link remaining rows only when there is an exact amount or text/payee match.
        for (ImportedTransaction row : transactions) {
            if (row.getRecurringMatch() != null
                    || !isEligibleRow(row)
                    || row.getRecurringCandidates().isEmpty()) {
                continue;
            }
            Long targetAccountId = resolveAccountId(row, accountScopes, defaultAccountId);
            if (targetAccountId == null) {
                continue;
            }
            AccountPool pool = pools.get(targetAccountId);
            if (pool == null) {
                continue;
            }
            RecurringCandidate best = findBestAutoMatch(row, pool, claimed);
            if (best != null) {
                claimed.add(candidateKey(best));
                row.setRecurringMatch(toMatch(best, true, RecurringMatchAction.LINK));
            }
        }
    }

    private static boolean isEligibleRow(ImportedTransaction row) {
        return row.getTransactionDate() != null
                && row.getAmount() != null
                && !row.isOpeningBalance()
                && !row.isTransfer()
                && !row.hasErrors()
                && !row.isSkippedByRule();
    }

    private static Long resolveAccountId(
            ImportedTransaction row, Map<String, Long> accountScopes, Long defaultAccountId) {
        String key =
                ImportStatementPositions.accountKey(row.getAccountName(), row.getAccountNumber());
        if (key != null && accountScopes != null && accountScopes.containsKey(key)) {
            return accountScopes.get(key);
        }
        return defaultAccountId;
    }

    private static AccountPool loadAccountPool(
            Long userId,
            Long accountId,
            TransactionRepository transactionRepository,
            RecurringTransactionRepository recurringTransactionRepository) {
        List<RecurringTransaction> allRules =
                recurringTransactionRepository.findByUserIdAndAccountId(userId, accountId);
        Map<Long, RecurringTransaction> rulesById = new HashMap<>();
        for (RecurringTransaction rule : allRules) {
            if (rule.getId() != null) {
                rulesById.put(rule.getId(), rule);
            }
        }

        List<Transaction> activeTxs = transactionRepository.findActiveByAccountId(accountId);
        List<PoolEntry> entries = new ArrayList<>();
        Set<String> existingRuleDates = new HashSet<>();
        for (Transaction tx : activeTxs) {
            if (!userId.equals(tx.getUserId())
                    || Boolean.TRUE.equals(tx.getIsDeleted())
                    || tx.getRecurringTransactionId() == null
                    || Boolean.TRUE.equals(tx.getIsReconciled())
                    || (tx.getExternalReference() != null && !tx.getExternalReference().isBlank())
                    || (tx.getType() != TransactionType.INCOME
                            && tx.getType() != TransactionType.EXPENSE)) {
                continue;
            }
            RecurringTransaction rule = rulesById.get(tx.getRecurringTransactionId());
            LocalDate expectedDate =
                    tx.getRecurringExpectedDate() != null
                            ? tx.getRecurringExpectedDate()
                            : tx.getDate();
            int tolerance =
                    rule != null ? rule.effectiveDateToleranceDays() : DEFAULT_DATE_TOLERANCE_DAYS;
            String description =
                    rule != null && rule.getDescription() != null
                            ? rule.getDescription()
                            : tx.getDescription();
            String payee =
                    rule != null && rule.getPayee() != null ? rule.getPayee() : tx.getPayee();
            entries.add(
                    new PoolEntry(
                            RecurringMatchKind.EXISTING_OCCURRENCE,
                            tx.getId(),
                            tx.getRecurringTransactionId(),
                            tx.getType(),
                            description,
                            payee,
                            expectedDate,
                            tx.getAmount().abs(),
                            tolerance));
            existingRuleDates.add(tx.getRecurringTransactionId() + ":" + expectedDate);
        }

        for (RecurringTransaction rule : allRules) {
            if (!Boolean.TRUE.equals(rule.getIsActive())
                    || (rule.getType() != TransactionType.INCOME
                            && rule.getType() != TransactionType.EXPENSE)
                    || rule.getNextOccurrence() == null) {
                continue;
            }
            if (rule.getEndDate() != null && rule.getNextOccurrence().isAfter(rule.getEndDate())) {
                continue;
            }
            if (existingRuleDates.contains(rule.getId() + ":" + rule.getNextOccurrence())) {
                continue;
            }
            entries.add(
                    new PoolEntry(
                            RecurringMatchKind.UPCOMING_OCCURRENCE,
                            null,
                            rule.getId(),
                            rule.getType(),
                            rule.getDescription(),
                            rule.getPayee(),
                            rule.getNextOccurrence(),
                            rule.getAmount().abs(),
                            rule.effectiveDateToleranceDays()));
        }

        return new AccountPool(entries);
    }

    private static List<ScoredCandidate> buildCandidates(
            ImportedTransaction row, AccountPool pool) {
        TransactionType rowType =
                row.getAmount().signum() >= 0 ? TransactionType.INCOME : TransactionType.EXPENSE;
        BigDecimal bankAbs = row.getAmount().abs();
        LocalDate bankDate = row.getTransactionDate();

        List<ScoredCandidate> result = new ArrayList<>();
        for (PoolEntry entry : pool.entries()) {
            if (entry.type() != rowType) {
                continue;
            }
            long dateDiff = ChronoUnit.DAYS.between(entry.expectedDate(), bankDate);
            if (Math.abs(dateDiff) > entry.toleranceDays()) {
                continue;
            }
            BigDecimal amountDiff = bankAbs.subtract(entry.expectedAmount());
            boolean exactAmount = amountDiff.compareTo(BigDecimal.ZERO) == 0;
            boolean textMatch = matchesText(row, entry.payee(), entry.description());
            RecurringCandidate candidate =
                    RecurringCandidate.builder()
                            .kind(entry.kind())
                            .transactionId(entry.transactionId())
                            .recurringTransactionId(entry.recurringTransactionId())
                            .ruleDescription(entry.description())
                            .rulePayee(entry.payee())
                            .expectedDate(entry.expectedDate())
                            .expectedAmount(entry.expectedAmount())
                            .amountDiff(amountDiff)
                            .dateDiffDays(dateDiff)
                            .build();
            result.add(new ScoredCandidate(candidate, exactAmount, textMatch));
        }

        result.sort(
                Comparator.comparing(ScoredCandidate::exactAmount, Comparator.reverseOrder())
                        .thenComparing(ScoredCandidate::textMatch, Comparator.reverseOrder())
                        .thenComparing(sc -> sc.candidate().getAmountDiff().abs())
                        .thenComparingLong(sc -> Math.abs(sc.candidate().getDateDiffDays()))
                        .thenComparing(sc -> sc.candidate().getExpectedDate()));
        return result;
    }

    private static RecurringCandidate findBestAutoMatch(
            ImportedTransaction row, AccountPool pool, Set<String> claimed) {
        for (RecurringCandidate candidate : row.getRecurringCandidates()) {
            String key = candidateKey(candidate);
            if (claimed.contains(key)) {
                continue;
            }
            boolean exactAmount = candidate.getAmountDiff().compareTo(BigDecimal.ZERO) == 0;
            boolean textMatch =
                    matchesText(row, candidate.getRulePayee(), candidate.getRuleDescription());
            if (exactAmount || textMatch) {
                return candidate;
            }
        }
        return null;
    }

    private static RecurringMatch toMatch(
            RecurringCandidate candidate, boolean autoMatched, RecurringMatchAction action) {
        return RecurringMatch.builder()
                .kind(candidate.getKind())
                .transactionId(candidate.getTransactionId())
                .recurringTransactionId(candidate.getRecurringTransactionId())
                .ruleDescription(candidate.getRuleDescription())
                .expectedDate(candidate.getExpectedDate())
                .expectedAmount(candidate.getExpectedAmount())
                .amountDiff(candidate.getAmountDiff())
                .autoMatched(autoMatched)
                .action(action)
                .build();
    }

    static boolean matchesText(ImportedTransaction row, String rulePayee, String ruleDescription) {
        String bankCombined =
                normalize(
                        joinNonBlank(
                                row.getOriginalPayee(),
                                row.getPayee(),
                                row.getDescription(),
                                row.getMemo()));
        if (bankCombined.isEmpty()) {
            return false;
        }
        List<String> bankTexts =
                List.of(
                        normalize(row.getOriginalPayee()),
                        normalize(row.getPayee()),
                        normalize(row.getDescription()));

        if (ruleMatchesBank(rulePayee, bankCombined, bankTexts)) {
            return true;
        }
        return ruleMatchesBank(ruleDescription, bankCombined, bankTexts);
    }

    private static boolean ruleMatchesBank(
            String ruleText, String bankCombined, List<String> bankTexts) {
        String normRule = normalize(ruleText);
        if (normRule.length() < MIN_TOKEN_LENGTH) {
            return false;
        }
        if (bankCombined.contains(normRule)) {
            return true;
        }
        for (String bankText : bankTexts) {
            if (bankText.length() >= MIN_TOKEN_LENGTH
                    && (normRule.contains(bankText)
                            || similarity(normRule, bankText) >= SIMILARITY_THRESHOLD)) {
                return true;
            }
        }
        Set<String> bankTokens = tokens(bankCombined);
        for (String token : meaningfulTokens(normRule)) {
            if (bankTokens.contains(token)) {
                return true;
            }
            for (String bankToken : bankTokens) {
                if (bankToken.length() >= MIN_TOKEN_LENGTH && bankToken.contains(token)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static Set<String> meaningfulTokens(String normalized) {
        return Arrays.stream(normalized.split(" "))
                .filter(t -> t.length() >= MIN_TOKEN_LENGTH && !STOP_WORDS.contains(t))
                .collect(Collectors.toSet());
    }

    private static Set<String> tokens(String normalized) {
        return Arrays.stream(normalized.split(" "))
                .filter(t -> !t.isBlank())
                .collect(Collectors.toSet());
    }

    private static String joinNonBlank(String... values) {
        return Arrays.stream(values)
                .filter(v -> v != null && !v.isBlank())
                .collect(Collectors.joining(" "));
    }

    static String normalize(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        String decomposed = Normalizer.normalize(value, Normalizer.Form.NFD);
        return decomposed
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", " ")
                .trim()
                .replaceAll("\\s+", " ");
    }

    private static double similarity(String s1, String s2) {
        int maxLen = Math.max(s1.length(), s2.length());
        if (maxLen == 0) {
            return 1.0;
        }
        return 1.0 - (double) levenshtein(s1, s2) / maxLen;
    }

    private static int levenshtein(String s1, String s2) {
        int[] prev = new int[s2.length() + 1];
        int[] curr = new int[s2.length() + 1];
        for (int j = 0; j <= s2.length(); j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= s1.length(); i++) {
            curr[0] = i;
            for (int j = 1; j <= s2.length(); j++) {
                int cost = s1.charAt(i - 1) == s2.charAt(j - 1) ? 0 : 1;
                curr[j] = Math.min(Math.min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev;
            prev = curr;
            curr = tmp;
        }
        return prev[s2.length()];
    }

    private record PoolEntry(
            RecurringMatchKind kind,
            Long transactionId,
            Long recurringTransactionId,
            TransactionType type,
            String description,
            String payee,
            LocalDate expectedDate,
            BigDecimal expectedAmount,
            int toleranceDays) {}

    private record AccountPool(List<PoolEntry> entries) {}

    private record ScoredCandidate(
            RecurringCandidate candidate, boolean exactAmount, boolean textMatch) {}

    /**
     * Reconciles a single imported row against its selected existing or upcoming recurring
     * occurrence, preserving the rule's category/description/payee/notes while adopting the bank
     * date, amount, and authoritative external reference.
     */
    static boolean reconcile(
            ImportedTransaction importedTx,
            Long targetAccountId,
            Long userId,
            boolean autoAdd,
            Set<String> claimedKeys,
            String currencyCode,
            BigDecimal amount,
            String externalRef,
            int descriptionMaxLength,
            int notesMaxLength,
            java.util.function.Function<String, String> payeeTruncator,
            java.util.function.BiFunction<String, Long, Long> payeeResolver,
            CurrencyRepository currencyRepository,
            TransactionRepository transactionRepository,
            RecurringTransactionRepository recurringTransactionRepository,
            AccountCurrencyService accountCurrencyService,
            TransactionService transactionService,
            NetWorthRepository netWorthRepository) {
        if (recurringTransactionRepository == null) {
            return false;
        }
        RecurringMatch match = importedTx.getRecurringMatch();
        if (match == null || match.getAction() != RecurringMatchAction.LINK) {
            return false;
        }
        String key = matchKey(match);
        if (claimedKeys.contains(key)) {
            return false;
        }
        Long currencyId =
                currencyRepository.findByCode(currencyCode).map(c -> c.getId()).orElse(null);

        if (match.getKind() == RecurringMatchKind.EXISTING_OCCURRENCE) {
            Transaction existing =
                    match.getTransactionId() == null
                            ? null
                            : transactionRepository
                                    .findByIdAndUserId(match.getTransactionId(), userId)
                                    .orElse(null);
            if (existing == null
                    || !targetAccountId.equals(existing.getAccountId())
                    || Boolean.TRUE.equals(existing.getIsDeleted())
                    || Boolean.TRUE.equals(existing.getIsReconciled())
                    || (existing.getExternalReference() != null
                            && !existing.getExternalReference().isBlank())) {
                return false;
            }
            LocalDate previousDate = existing.getDate();
            existing.setDate(importedTx.getTransactionDate());
            existing.setAmount(amount);
            existing.setCurrency(currencyCode);
            existing.setCurrencyId(currencyId);
            existing.setExternalReference(externalRef);
            existing.setImportSessionId(importedTx.getImportSessionId());
            existing.setIsReconciled(true);
            existing.setBankReviewPending(autoAdd);
            applyFxFields(existing, importedTx, currencyCode, amount);
            accountCurrencyService.book(existing, userId);
            Transaction saved = transactionRepository.save(existing);
            transactionService.syncTransactionFts(saved, saved.getDescription(), saved.getNotes());
            if (previousDate != null
                    && previousDate.isBefore(saved.getDate())
                    && !previousDate.isAfter(ReportingClock.today())) {
                netWorthRepository.deleteByUserIdAndSnapshotDateBetween(
                        userId, previousDate.withDayOfMonth(1), ReportingClock.today());
            }
            claimedKeys.add(key);
            return true;
        }

        if (match.getKind() == RecurringMatchKind.UPCOMING_OCCURRENCE) {
            RecurringTransaction template =
                    match.getRecurringTransactionId() == null
                            ? null
                            : recurringTransactionRepository
                                    .findByIdAndUserId(match.getRecurringTransactionId(), userId)
                                    .orElse(null);
            if (template == null
                    || !Boolean.TRUE.equals(template.getIsActive())
                    || !targetAccountId.equals(template.getAccountId())
                    || match.getExpectedDate() == null
                    || !match.getExpectedDate().equals(template.getNextOccurrence())) {
                return false;
            }
            TransactionType rowType =
                    importedTx.getAmount().compareTo(BigDecimal.ZERO) >= 0
                            ? TransactionType.INCOME
                            : TransactionType.EXPENSE;
            if (template.getType() != rowType) {
                return false;
            }
            String payeeName = payeeTruncator.apply(template.getPayee());
            Long payeeId = payeeResolver.apply(payeeName, userId);
            Transaction created =
                    Transaction.builder()
                            .importSessionId(importedTx.getImportSessionId())
                            .userId(userId)
                            .accountId(targetAccountId)
                            .date(importedTx.getTransactionDate())
                            .amount(amount)
                            .currency(currencyCode)
                            .currencyId(currencyId)
                            .categoryId(template.getCategoryId())
                            .description(truncate(template.getDescription(), descriptionMaxLength))
                            .notes(truncate(template.getNotes(), notesMaxLength))
                            .payee(payeeName)
                            .payeeId(payeeId)
                            .type(template.getType())
                            .externalReference(externalRef)
                            .recurringTransactionId(template.getId())
                            .recurringExpectedDate(match.getExpectedDate())
                            .isReconciled(true)
                            .bankReviewPending(autoAdd)
                            .isDeleted(false)
                            .build();
            applyFxFields(created, importedTx, currencyCode, amount);
            accountCurrencyService.book(created, userId);
            Transaction saved = transactionRepository.save(created);
            transactionService.syncTransactionFts(saved, saved.getDescription(), saved.getNotes());
            LocalDate next = template.calculateNextOccurrence();
            template.setNextOccurrence(next);
            if (template.getEndDate() != null && next.isAfter(template.getEndDate())) {
                template.setIsActive(false);
            }
            recurringTransactionRepository.save(template);
            claimedKeys.add(key);
            return true;
        }
        return false;
    }

    private static void applyFxFields(
            Transaction tx,
            ImportedTransaction importedTx,
            String currencyCode,
            BigDecimal amount) {
        if (importedTx.getOriginalAmount() != null
                && importedTx.getOriginalAmount().signum() > 0
                && importedTx.getOriginalCurrency() != null) {
            tx.setOriginalAmount(importedTx.getOriginalAmount());
            tx.setOriginalCurrency(importedTx.getOriginalCurrency());
            tx.setConversionRate(
                    amount.divide(
                            importedTx.getOriginalAmount(), java.math.MathContext.DECIMAL128));
        } else if (importedTx.getCurrency() != null
                && !importedTx.getCurrency().isBlank()
                && !importedTx.getCurrency().equalsIgnoreCase(currencyCode)
                && importedTx.getAmount().signum() != 0) {
            BigDecimal originalAmount = importedTx.getAmount().abs();
            tx.setOriginalAmount(originalAmount);
            tx.setOriginalCurrency(importedTx.getCurrency());
            tx.setConversionRate(
                    amount.divide(originalAmount, 18, java.math.RoundingMode.HALF_EVEN));
        } else {
            tx.setOriginalAmount(null);
            tx.setOriginalCurrency(null);
            tx.setConversionRate(null);
        }
    }

    private static String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }
}
