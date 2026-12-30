package org.openfinance.service;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.openfinance.dto.TransactionResponse;
import org.openfinance.entity.EntityType;
import org.openfinance.entity.OperationType;
import org.openfinance.entity.RecurringTransaction;
import org.openfinance.entity.Transaction;
import org.openfinance.entity.TransactionType;
import org.openfinance.exception.ResourceNotFoundException;
import org.openfinance.mapper.TransactionMapper;
import org.openfinance.repository.NetWorthRepository;
import org.openfinance.repository.RecurringTransactionRepository;
import org.openfinance.repository.TransactionRepository;
import org.openfinance.service.history.ReversibleOperation;
import org.openfinance.util.ReportingClock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class RecurringReconciliationServiceImpl implements RecurringReconciliationService {
    private static final int CANDIDATE_WINDOW_DAYS = 15;

    private final RecurringTransactionRepository recurringTransactionRepository;
    private final TransactionRepository transactionRepository;
    private final TransactionMapper transactionMapper;
    private final TransactionService transactionService;
    private final AccountService accountService;
    private final NetWorthRepository netWorthRepository;

    @Override
    @Transactional(readOnly = true)
    public List<TransactionResponse> listOccurrences(Long userId, Long recurringId) {
        requireRule(userId, recurringId);
        return transactionRepository
                .findByUserIdAndRecurringTransactionIdAndIsDeletedFalseOrderByDateDesc(
                        userId, recurringId)
                .stream()
                .map(transactionMapper::toResponse)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<TransactionResponse> findCandidates(
            Long userId, Long recurringId, Long occurrenceId) {
        requireRule(userId, recurringId);
        Transaction occurrence = requireOccurrence(userId, recurringId, occurrenceId);
        if (Boolean.TRUE.equals(occurrence.getIsReconciled())) {
            return List.of();
        }
        LocalDate expectedDate =
                occurrence.getRecurringExpectedDate() != null
                        ? occurrence.getRecurringExpectedDate()
                        : occurrence.getDate();

        return transactionRepository.findActiveByAccountId(occurrence.getAccountId()).stream()
                .filter(tx -> userId.equals(tx.getUserId()))
                .filter(tx -> !tx.getId().equals(occurrenceId))
                .filter(tx -> !Boolean.TRUE.equals(tx.getIsDeleted()))
                .filter(tx -> tx.getType() == occurrence.getType())
                .filter(tx -> tx.getRecurringTransactionId() == null)
                .filter(tx -> tx.getTransferId() == null)
                .filter(
                        tx ->
                                Math.abs(ChronoUnit.DAYS.between(expectedDate, tx.getDate()))
                                        <= CANDIDATE_WINDOW_DAYS)
                .sorted(
                        Comparator.comparingLong(
                                        (Transaction tx) ->
                                                Math.abs(
                                                        ChronoUnit.DAYS.between(
                                                                expectedDate, tx.getDate())))
                                .thenComparing(
                                        tx ->
                                                tx.getAmount()
                                                        .abs()
                                                        .subtract(occurrence.getAmount().abs())
                                                        .abs()))
                .map(transactionMapper::toResponse)
                .toList();
    }

    @Override
    @Transactional
    @ReversibleOperation(
            entity = EntityType.TRANSACTION,
            operation = OperationType.UPDATE,
            userArgument = 0,
            idArgument = 2)
    public TransactionResponse reconcileOccurrence(
            Long userId, Long recurringId, Long occurrenceId, Long bankTransactionId) {
        requireRule(userId, recurringId);
        Transaction occurrence = requireOccurrence(userId, recurringId, occurrenceId);
        if (Boolean.TRUE.equals(occurrence.getIsReconciled())) {
            throw new IllegalStateException("Recurring occurrence is already reconciled");
        }
        Transaction bankTx =
                transactionRepository
                        .findByIdAndUserId(bankTransactionId, userId)
                        .filter(tx -> !Boolean.TRUE.equals(tx.getIsDeleted()))
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Transaction not found: " + bankTransactionId));
        if (bankTx.getId().equals(occurrenceId)) {
            throw new IllegalArgumentException(
                    "Cannot reconcile a recurring occurrence with itself");
        }
        if (!occurrence.getAccountId().equals(bankTx.getAccountId())
                || occurrence.getType() != bankTx.getType()
                || bankTx.getRecurringTransactionId() != null
                || bankTx.getTransferId() != null) {
            throw new IllegalArgumentException(
                    "Transaction is not eligible to reconcile this recurring occurrence");
        }

        LocalDate previousDate = occurrence.getDate();
        occurrence.setDate(bankTx.getDate());
        occurrence.setAmount(bankTx.getAmount());
        occurrence.setCurrency(bankTx.getCurrency());
        occurrence.setCurrencyId(bankTx.getCurrencyId());
        occurrence.setAccountAmount(bankTx.getAccountAmount());
        occurrence.setAccountCurrency(bankTx.getAccountCurrency());
        occurrence.setOriginalAmount(bankTx.getOriginalAmount());
        occurrence.setOriginalCurrency(bankTx.getOriginalCurrency());
        occurrence.setConversionRate(bankTx.getConversionRate());
        occurrence.setExternalReference(bankTx.getExternalReference());
        occurrence.setImportSessionId(bankTx.getImportSessionId());
        occurrence.setIsReconciled(true);

        bankTx.setIsDeleted(true);

        Transaction savedOccurrence = transactionRepository.save(occurrence);
        transactionRepository.save(bankTx);
        transactionService.syncTransactionFts(
                savedOccurrence, savedOccurrence.getDescription(), savedOccurrence.getNotes());
        accountService.recalculateBalance(savedOccurrence.getAccountId(), userId);

        LocalDate earliest =
                previousDate != null && previousDate.isBefore(savedOccurrence.getDate())
                        ? previousDate
                        : savedOccurrence.getDate();
        if (earliest != null && !earliest.isAfter(ReportingClock.today())) {
            netWorthRepository.deleteByUserIdAndSnapshotDateBetween(
                    userId, earliest.withDayOfMonth(1), ReportingClock.today());
        }

        log.info(
                "Reconciled recurring occurrence {} (rule {}) with transaction {} for user {}",
                occurrenceId,
                recurringId,
                bankTransactionId,
                userId);
        return transactionMapper.toResponse(savedOccurrence);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TransactionResponse> findUpcomingCandidates(Long userId, Long recurringId) {
        RecurringTransaction rule = requireRule(userId, recurringId);
        if (!Boolean.TRUE.equals(rule.getIsActive())
                || rule.getNextOccurrence() == null
                || rule.getType() == TransactionType.TRANSFER
                || (rule.getEndDate() != null
                        && rule.getNextOccurrence().isAfter(rule.getEndDate()))) {
            return List.of();
        }
        LocalDate expectedDate = rule.getNextOccurrence();
        return transactionRepository.findActiveByAccountId(rule.getAccountId()).stream()
                .filter(tx -> userId.equals(tx.getUserId()))
                .filter(tx -> !Boolean.TRUE.equals(tx.getIsDeleted()))
                .filter(tx -> tx.getType() == rule.getType())
                .filter(tx -> tx.getRecurringTransactionId() == null)
                .filter(tx -> tx.getTransferId() == null)
                .filter(
                        tx ->
                                Math.abs(ChronoUnit.DAYS.between(expectedDate, tx.getDate()))
                                        <= CANDIDATE_WINDOW_DAYS)
                .sorted(
                        Comparator.comparingLong(
                                        (Transaction tx) ->
                                                Math.abs(
                                                        ChronoUnit.DAYS.between(
                                                                expectedDate, tx.getDate())))
                                .thenComparing(
                                        tx ->
                                                tx.getAmount()
                                                        .abs()
                                                        .subtract(rule.getAmount().abs())
                                                        .abs()))
                .map(transactionMapper::toResponse)
                .toList();
    }

    @Override
    @Transactional
    @ReversibleOperation(
            entity = EntityType.RECURRING_TRANSACTION,
            operation = OperationType.UPDATE,
            userArgument = 0,
            idArgument = 1)
    public TransactionResponse reconcileUpcomingOccurrence(
            Long userId, Long recurringId, Long bankTransactionId) {
        RecurringTransaction rule = requireRule(userId, recurringId);
        if (!Boolean.TRUE.equals(rule.getIsActive())
                || rule.getNextOccurrence() == null
                || rule.getType() == TransactionType.TRANSFER
                || (rule.getEndDate() != null
                        && rule.getNextOccurrence().isAfter(rule.getEndDate()))) {
            throw new IllegalStateException(
                    "Recurring rule does not have an eligible upcoming occurrence");
        }
        Transaction bankTx =
                transactionRepository
                        .findByIdAndUserId(bankTransactionId, userId)
                        .filter(tx -> !Boolean.TRUE.equals(tx.getIsDeleted()))
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Transaction not found: " + bankTransactionId));
        if (!rule.getAccountId().equals(bankTx.getAccountId())
                || rule.getType() != bankTx.getType()
                || bankTx.getRecurringTransactionId() != null
                || bankTx.getTransferId() != null) {
            throw new IllegalArgumentException(
                    "Transaction is not eligible to reconcile this recurring rule");
        }

        LocalDate expectedDate = rule.getNextOccurrence();
        bankTx.setRecurringTransactionId(rule.getId());
        bankTx.setRecurringExpectedDate(expectedDate);
        bankTx.setIsReconciled(true);
        if (rule.getCategoryId() != null) {
            bankTx.setCategoryId(rule.getCategoryId());
        }
        if (rule.getDescription() != null && !rule.getDescription().isBlank()) {
            bankTx.setDescription(rule.getDescription());
        }
        if (rule.getNotes() != null && !rule.getNotes().isBlank()) {
            bankTx.setNotes(rule.getNotes());
        }

        Transaction savedTx = transactionRepository.save(bankTx);
        transactionService.syncTransactionFts(
                savedTx, savedTx.getDescription(), savedTx.getNotes());

        LocalDate next = rule.calculateNextOccurrence();
        rule.setNextOccurrence(next);
        if (rule.getEndDate() != null && next.isAfter(rule.getEndDate())) {
            rule.setIsActive(false);
        }
        recurringTransactionRepository.save(rule);

        log.info(
                "Reconciled upcoming occurrence {} (rule {}) with transaction {} for user {}",
                expectedDate,
                recurringId,
                bankTransactionId,
                userId);
        return transactionMapper.toResponse(savedTx);
    }

    private RecurringTransaction requireRule(Long userId, Long recurringId) {
        return recurringTransactionRepository
                .findByIdAndUserId(recurringId, userId)
                .orElseThrow(
                        () ->
                                new ResourceNotFoundException(
                                        "Recurring transaction not found: " + recurringId));
    }

    private Transaction requireOccurrence(Long userId, Long recurringId, Long occurrenceId) {
        Transaction occurrence =
                transactionRepository
                        .findByIdAndUserId(occurrenceId, userId)
                        .filter(tx -> !Boolean.TRUE.equals(tx.getIsDeleted()))
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Recurring occurrence not found: " + occurrenceId));
        if (!recurringId.equals(occurrence.getRecurringTransactionId())) {
            throw new IllegalArgumentException(
                    "Transaction does not belong to recurring rule " + recurringId);
        }
        return occurrence;
    }
}
