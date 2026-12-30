package org.openfinance.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.YearMonth;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("CreditCardCycleCalculator")
class CreditCardCycleCalculatorTest {

    @Test
    @DisplayName("computes cycle when dueDay >= closingDay (e.g. closing 10, due 17)")
    void shouldComputeCycleWhenDueAfterClosing() {
        CreditCardCycleCalculator.CycleBounds bounds =
                CreditCardCycleCalculator.cycleForMonth(YearMonth.of(2027, 1), 10, 17);

        assertThat(bounds.periodStart()).isEqualTo(LocalDate.of(2026, 12, 11));
        assertThat(bounds.periodEnd()).isEqualTo(LocalDate.of(2027, 1, 10));
        assertThat(bounds.closingDate()).isEqualTo(LocalDate.of(2027, 1, 10));
        assertThat(bounds.dueDate()).isEqualTo(LocalDate.of(2027, 1, 17));

        assertThat(
                        CreditCardCycleCalculator.referenceMonthForDate(
                                LocalDate.of(2026, 12, 15), 10, 17))
                .isEqualTo(YearMonth.of(2027, 1));
        assertThat(
                        CreditCardCycleCalculator.referenceMonthForDate(
                                LocalDate.of(2026, 12, 10), 10, 17))
                .isEqualTo(YearMonth.of(2026, 12));
    }

    @Test
    @DisplayName("computes cycle when dueDay < closingDay (e.g. closing 25, due 5)")
    void shouldComputeCycleWhenDueBeforeClosing() {
        CreditCardCycleCalculator.CycleBounds bounds =
                CreditCardCycleCalculator.cycleForMonth(YearMonth.of(2027, 1), 25, 5);

        assertThat(bounds.periodStart()).isEqualTo(LocalDate.of(2026, 11, 26));
        assertThat(bounds.periodEnd()).isEqualTo(LocalDate.of(2026, 12, 25));
        assertThat(bounds.closingDate()).isEqualTo(LocalDate.of(2026, 12, 25));
        assertThat(bounds.dueDate()).isEqualTo(LocalDate.of(2027, 1, 5));

        assertThat(
                        CreditCardCycleCalculator.referenceMonthForDate(
                                LocalDate.of(2026, 12, 26), 25, 5))
                .isEqualTo(YearMonth.of(2027, 2));
    }

    @Test
    @DisplayName("clamps day 31 safely in February and computes best purchase date")
    void shouldClampShortMonthsAndComputeBestPurchaseDate() {
        CreditCardCycleCalculator.CycleBounds feb =
                CreditCardCycleCalculator.cycleForMonth(YearMonth.of(2027, 2), 31, 31);

        assertThat(feb.closingDate()).isEqualTo(LocalDate.of(2027, 2, 28));
        assertThat(feb.dueDate()).isEqualTo(LocalDate.of(2027, 2, 28));
        assertThat(CreditCardCycleCalculator.bestPurchaseDate(LocalDate.of(2026, 12, 23), 10, 17))
                .isEqualTo(LocalDate.of(2027, 1, 11));
    }
}
