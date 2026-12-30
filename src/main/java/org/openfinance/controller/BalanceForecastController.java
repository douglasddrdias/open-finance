package org.openfinance.controller;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.openfinance.dto.BalanceForecastResponse;
import org.openfinance.entity.User;
import org.openfinance.service.BalanceForecastService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** REST controller for virtual future balance forecasts. */
@RestController
@RequestMapping("/api/v1/forecast")
@RequiredArgsConstructor
@Slf4j
public class BalanceForecastController {

    private final BalanceForecastService balanceForecastService;

    @GetMapping("/balances")
    public ResponseEntity<BalanceForecastResponse> getBalanceForecast(
            @RequestParam(name = "days", defaultValue = "90") int days,
            @RequestParam(name = "accountId", required = false) Long accountId,
            @RequestParam(name = "includeCreditCards", defaultValue = "true")
                    boolean includeCreditCards,
            Authentication authentication) {
        User user = (User) authentication.getPrincipal();
        log.debug(
                "Balance forecast requested by user={} days={} accountId={} includeCreditCards={}",
                user.getId(),
                days,
                accountId,
                includeCreditCards);
        return ResponseEntity.ok(
                balanceForecastService.getBalanceForecast(
                        user.getId(), days, accountId, includeCreditCards));
    }
}
