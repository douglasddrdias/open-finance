package org.openfinance.dto;

/** Origin of a projected balance forecast event. */
public enum BalanceForecastSourceType {
    RECURRING_INCOME,
    RECURRING_EXPENSE,
    RECURRING_TRANSFER_IN,
    RECURRING_TRANSFER_OUT,
    CREDIT_CARD_STATEMENT
}
