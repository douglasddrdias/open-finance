package org.openfinance.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.text.Normalizer;
import java.time.YearMonth;
import java.util.Locale;
import lombok.extern.slf4j.Slf4j;
import org.openfinance.dto.ImportParseResult;
import org.openfinance.dto.ImportedTransaction;
import org.openfinance.entity.Account;
import org.openfinance.entity.AccountType;
import org.openfinance.entity.CreditCardStatement;
import org.openfinance.entity.ImportSession;
import org.openfinance.entity.PaymentMethod;
import org.openfinance.entity.Transaction;
import org.openfinance.repository.AccountRepository;

/** Links imported credit card transactions to their monthly {@link CreditCardStatement}. */
@Slf4j
final class ImportedStatementLinker {

    private ImportedStatementLinker() {}

    static void attachIfApplicable(
            CreditCardStatementService statementService,
            AccountRepository accountRepository,
            ObjectMapper objectMapper,
            Transaction transaction,
            ImportedTransaction importedTx,
            ImportSession session,
            Long userId) {
        if (statementService == null
                || transaction.getAccountId() == null
                || transaction.getStatementId() != null) {
            return;
        }
        Account account =
                accountRepository
                        .findByIdAndUserId(transaction.getAccountId(), userId)
                        .orElse(null);
        if (account == null || account.getType() != AccountType.CREDIT_CARD) {
            return;
        }

        ImportParseResult.StatementMetadata meta = readMetadata(objectMapper, session);
        String refMonthStr = importedTx.getStatementReferenceMonth();
        if ((refMonthStr == null || refMonthStr.isBlank()) && meta != null) {
            refMonthStr = meta.getReferenceMonth();
        }
        YearMonth referenceMonth = resolveReferenceMonth(refMonthStr, transaction, account);

        CreditCardStatement statement =
                statementService.upsertStatementFromImport(
                        userId,
                        account,
                        referenceMonth,
                        meta != null ? meta.getClosingDate() : null,
                        meta != null ? meta.getDueDate() : null,
                        meta != null ? meta.getDeclaredTotal() : null,
                        meta != null ? meta.getOpenStatement() : null,
                        session != null ? session.getId() : null);
        transaction.setStatementId(statement.getId());
    }

    private static YearMonth resolveReferenceMonth(
            String refMonthStr, Transaction transaction, Account account) {
        if (refMonthStr != null && !refMonthStr.isBlank()) {
            try {
                return YearMonth.parse(refMonthStr.trim());
            } catch (Exception ignored) {
                // fall back to cycle calculation
            }
        }
        return CreditCardCycleCalculator.referenceMonthForDate(
                transaction.getDate(),
                account.getStatementClosingDay(),
                account.getStatementDueDay());
    }

    private static ImportParseResult.StatementMetadata readMetadata(
            ObjectMapper objectMapper, ImportSession session) {
        if (session == null
                || session.getMetadata() == null
                || !session.getMetadata().contains("\"statementMetadata\"")) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(session.getMetadata());
            JsonNode node = root.path("statementMetadata");
            if (node.isMissingNode() || node.isNull()) {
                return null;
            }
            return objectMapper.treeToValue(node, ImportParseResult.StatementMetadata.class);
        } catch (Exception ex) {
            log.warn(
                    "Failed to parse statementMetadata from import session {}",
                    session.getId(),
                    ex);
            return null;
        }
    }

    static AccountType mapQifAccountType(String qifAccountType) {
        if (qifAccountType == null || qifAccountType.isBlank()) {
            return AccountType.CHECKING;
        }
        return switch (qifAccountType.trim().toLowerCase(Locale.ROOT)) {
            case "bank" -> AccountType.CHECKING;
            case "ccard" -> AccountType.CREDIT_CARD;
            case "cash" -> AccountType.CASH;
            case "oth a", "invst" -> AccountType.INVESTMENT;
            default -> AccountType.OTHER;
        };
    }

    static PaymentMethod mapPaymentMethod(String rawMode) {
        if (rawMode == null || rawMode.isBlank()) {
            return null;
        }
        String normalized =
                Normalizer.normalize(rawMode, Normalizer.Form.NFD)
                        .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                        .trim()
                        .toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "debit", "debit_card" -> PaymentMethod.DEBIT_CARD;
            case "credit", "credit_card" -> PaymentMethod.CREDIT_CARD;
            case "virement", "transfer", "bank_transfer" -> PaymentMethod.BANK_TRANSFER;
            case "prelevement", "direct debit", "direct_debit" -> PaymentMethod.DIRECT_DEBIT;
            case "cheque", "check" -> PaymentMethod.CHEQUE;
            case "especes", "cash" -> PaymentMethod.CASH;
            case "depot", "deposit" -> PaymentMethod.DEPOSIT;
            case "en ligne", "online" -> PaymentMethod.ONLINE;
            default -> null;
        };
    }
}
