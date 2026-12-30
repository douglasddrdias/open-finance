package org.openfinance.controller;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.openfinance.dto.BalanceForecastResponse;
import org.openfinance.entity.User;
import org.openfinance.service.BalanceForecastService;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@ExtendWith(MockitoExtension.class)
@DisplayName("BalanceForecastController Unit Tests")
class BalanceForecastControllerTest {

    @Mock private BalanceForecastService balanceForecastService;

    private MockMvc mockMvc;
    private Authentication authentication;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = new ObjectMapper();
        objectMapper.registerModule(new JavaTimeModule());
        mockMvc =
                MockMvcBuilders.standaloneSetup(
                                new BalanceForecastController(balanceForecastService))
                        .setMessageConverters(new MappingJackson2HttpMessageConverter(objectMapper))
                        .build();

        User user = User.builder().id(42L).build();
        authentication = new UsernamePasswordAuthenticationToken(user, null, List.of());
    }

    @Test
    @DisplayName("Should return balance forecast with default parameters")
    void shouldReturnForecastWithDefaults() throws Exception {
        BalanceForecastResponse response =
                BalanceForecastResponse.builder()
                        .currency("BRL")
                        .baseCurrency("BRL")
                        .startDate(LocalDate.of(2026, 1, 15))
                        .endDate(LocalDate.of(2026, 4, 15))
                        .days(90)
                        .includeCreditCards(true)
                        .creditCardsApplied(true)
                        .startingBalance(new BigDecimal("1000.00"))
                        .endingBalance(new BigDecimal("1500.00"))
                        .netChange(new BigDecimal("500.00"))
                        .netChangePercentage(new BigDecimal("50.00"))
                        .lowestBalance(new BigDecimal("800.00"))
                        .lowestBalanceDate(LocalDate.of(2026, 1, 20))
                        .totalInflows(new BigDecimal("1000.00"))
                        .totalOutflows(new BigDecimal("300.00"))
                        .totalCreditCardOutflows(new BigDecimal("200.00"))
                        .hasNegativeBalance(false)
                        .includedAccounts(List.of())
                        .points(List.of())
                        .events(List.of())
                        .build();

        when(balanceForecastService.getBalanceForecast(42L, 90, null, true)).thenReturn(response);

        mockMvc.perform(get("/api/v1/forecast/balances").principal(authentication))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currency").value("BRL"))
                .andExpect(jsonPath("$.days").value(90))
                .andExpect(jsonPath("$.creditCardsApplied").value(true))
                .andExpect(jsonPath("$.startingBalance").value(1000.00))
                .andExpect(jsonPath("$.endingBalance").value(1500.00))
                .andExpect(jsonPath("$.hasNegativeBalance").value(false));

        verify(balanceForecastService).getBalanceForecast(42L, 90, null, true);
    }

    @Test
    @DisplayName("Should forward explicit query parameters to service")
    void shouldForwardQueryParameters() throws Exception {
        BalanceForecastResponse response =
                BalanceForecastResponse.builder()
                        .currency("USD")
                        .baseCurrency("BRL")
                        .days(30)
                        .accountId(7L)
                        .includeCreditCards(false)
                        .creditCardsApplied(false)
                        .includedAccounts(List.of())
                        .points(List.of())
                        .events(List.of())
                        .build();

        when(balanceForecastService.getBalanceForecast(42L, 30, 7L, false)).thenReturn(response);

        mockMvc.perform(
                        get("/api/v1/forecast/balances")
                                .param("days", "30")
                                .param("accountId", "7")
                                .param("includeCreditCards", "false")
                                .principal(authentication))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accountId").value(7))
                .andExpect(jsonPath("$.days").value(30))
                .andExpect(jsonPath("$.creditCardsApplied").value(false));

        verify(balanceForecastService).getBalanceForecast(42L, 30, 7L, false);
    }
}
