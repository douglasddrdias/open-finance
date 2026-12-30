package org.openfinance.service;

import org.openfinance.dto.BalanceForecastResponse;

/** Computes virtual future balance forecasts for cash accounts. */
public interface BalanceForecastService {

    /**
     * Builds a day-by-day balance projection from today through {@code today + days} using active
     * recurring transactions and optionally upcoming credit card statements/installments.
     */
    BalanceForecastResponse getBalanceForecast(
            Long userId, int days, Long accountId, boolean includeCreditCards);
}
