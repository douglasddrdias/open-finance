package org.openfinance.service;

import java.time.LocalDate;
import java.time.YearMonth;

/**
 * Pure date calculator for monthly credit card billing cycles.
 *
 * <p>Convention: {@code referenceMonth} (YYYY-MM) represents the statement's due month.
 *
 * <ul>
 *   <li>When {@code closingDay} is not configured, the cycle falls back to the calendar month with
 *       due date in the same month (default day 10 or configured {@code dueDay}).
 *   <li>When {@code dueDay >= closingDay} (e.g. closing 10, due 17), closing and due fall in {@code
 *       referenceMonth}, and the billing period covers the day after previous month's closing
 *       through this month's closing.
 *   <li>When {@code dueDay < closingDay} (e.g. closing 25, due 5), due falls in {@code
 *       referenceMonth}, closing falls in {@code referenceMonth - 1}, and the billing period covers
 *       the day after {@code referenceMonth - 2}'s closing through {@code referenceMonth - 1}'s
 *       closing.
 * </ul>
 */
public final class CreditCardCycleCalculator {

    private static final int DEFAULT_DUE_DAY = 10;

    private CreditCardCycleCalculator() {}

    public record CycleBounds(
            YearMonth referenceMonth,
            LocalDate periodStart,
            LocalDate periodEnd,
            LocalDate closingDate,
            LocalDate dueDate) {}

    public static CycleBounds cycleForMonth(
            YearMonth referenceMonth, Integer closingDay, Integer dueDay) {
        int resolvedDueDay = dueDay != null ? dueDay : DEFAULT_DUE_DAY;
        if (closingDay == null) {
            LocalDate start = referenceMonth.atDay(1);
            LocalDate end = referenceMonth.atEndOfMonth();
            LocalDate due = clampDay(referenceMonth, resolvedDueDay);
            return new CycleBounds(referenceMonth, start, end, end, due);
        }

        LocalDate dueDate = clampDay(referenceMonth, resolvedDueDay);
        YearMonth closingMonth =
                resolvedDueDay < closingDay ? referenceMonth.minusMonths(1) : referenceMonth;
        LocalDate closingDate = clampDay(closingMonth, closingDay);
        LocalDate previousClosing = clampDay(closingMonth.minusMonths(1), closingDay);
        LocalDate periodStart = previousClosing.plusDays(1);
        return new CycleBounds(referenceMonth, periodStart, closingDate, closingDate, dueDate);
    }

    public static YearMonth referenceMonthForDate(
            LocalDate date, Integer closingDay, Integer dueDay) {
        if (closingDay == null) {
            return YearMonth.from(date);
        }
        YearMonth base = YearMonth.from(date);
        for (int offset = -1; offset <= 2; offset++) {
            YearMonth candidate = base.plusMonths(offset);
            CycleBounds bounds = cycleForMonth(candidate, closingDay, dueDay);
            if (!date.isBefore(bounds.periodStart()) && !date.isAfter(bounds.periodEnd())) {
                return candidate;
            }
        }
        return base;
    }

    public static LocalDate bestPurchaseDate(
            LocalDate referenceDate, Integer closingDay, Integer dueDay) {
        if (closingDay == null) {
            return YearMonth.from(referenceDate).plusMonths(1).atDay(1);
        }
        YearMonth currentMonth = referenceMonthForDate(referenceDate, closingDay, dueDay);
        CycleBounds current = cycleForMonth(currentMonth, closingDay, dueDay);
        return current.closingDate().plusDays(1);
    }

    public static LocalDate clampDay(YearMonth month, int day) {
        int clamped = Math.max(1, Math.min(day, month.lengthOfMonth()));
        return month.atDay(clamped);
    }
}
