package org.openfinance.controller;

import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.openfinance.dto.CreditCardOverviewResponse;
import org.openfinance.dto.CreditCardStatementDetailResponse;
import org.openfinance.dto.CreditCardStatementSummaryResponse;
import org.openfinance.dto.InstallmentCommitmentMonthResponse;
import org.openfinance.dto.LinkStatementPaymentRequest;
import org.openfinance.dto.PayCreditCardStatementRequest;
import org.openfinance.dto.TransactionResponse;
import org.openfinance.entity.User;
import org.openfinance.service.CreditCardStatementService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** REST controller for credit card statements, limit utilization, payments, and installments. */
@RestController
@RequestMapping("/api/v1/credit-cards")
@RequiredArgsConstructor
@Slf4j
public class CreditCardStatementController {

    private final CreditCardStatementService statementService;

    @GetMapping
    public ResponseEntity<List<CreditCardOverviewResponse>> listCards(
            Authentication authentication) {
        User user = (User) authentication.getPrincipal();
        return ResponseEntity.ok(statementService.listCardOverviews(user.getId()));
    }

    @GetMapping("/{accountId}")
    public ResponseEntity<CreditCardOverviewResponse> getCardOverview(
            @PathVariable("accountId") Long accountId, Authentication authentication) {
        User user = (User) authentication.getPrincipal();
        return ResponseEntity.ok(statementService.getCardOverview(user.getId(), accountId));
    }

    @GetMapping("/{accountId}/statements")
    public ResponseEntity<List<CreditCardStatementSummaryResponse>> listStatements(
            @PathVariable("accountId") Long accountId,
            @RequestParam(name = "futureMonths", defaultValue = "6") int futureMonths,
            Authentication authentication) {
        User user = (User) authentication.getPrincipal();
        return ResponseEntity.ok(
                statementService.listStatements(user.getId(), accountId, futureMonths));
    }

    @GetMapping("/{accountId}/statements/{referenceMonth}")
    public ResponseEntity<CreditCardStatementDetailResponse> getStatementDetail(
            @PathVariable("accountId") Long accountId,
            @PathVariable("referenceMonth") String referenceMonth,
            Authentication authentication) {
        User user = (User) authentication.getPrincipal();
        return ResponseEntity.ok(
                statementService.getStatementDetail(user.getId(), accountId, referenceMonth));
    }

    @PostMapping("/{accountId}/statements/{referenceMonth}/ensure")
    public ResponseEntity<CreditCardStatementDetailResponse> ensureStatement(
            @PathVariable("accountId") Long accountId,
            @PathVariable("referenceMonth") String referenceMonth,
            Authentication authentication) {
        User user = (User) authentication.getPrincipal();
        return ResponseEntity.ok(
                statementService.ensureStatement(user.getId(), accountId, referenceMonth));
    }

    @GetMapping("/{accountId}/installments")
    public ResponseEntity<List<InstallmentCommitmentMonthResponse>> getMonthlyCommitments(
            @PathVariable("accountId") Long accountId,
            @RequestParam(name = "monthsAhead", defaultValue = "12") int monthsAhead,
            Authentication authentication) {
        User user = (User) authentication.getPrincipal();
        return ResponseEntity.ok(
                statementService.getMonthlyCommitments(user.getId(), accountId, monthsAhead));
    }

    @PostMapping("/statements/{statementId}/close")
    public ResponseEntity<CreditCardStatementDetailResponse> closeStatement(
            @PathVariable("statementId") Long statementId, Authentication authentication) {
        User user = (User) authentication.getPrincipal();
        return ResponseEntity.ok(statementService.closeStatement(user.getId(), statementId));
    }

    @PostMapping("/statements/{statementId}/reopen")
    public ResponseEntity<CreditCardStatementDetailResponse> reopenStatement(
            @PathVariable("statementId") Long statementId, Authentication authentication) {
        User user = (User) authentication.getPrincipal();
        return ResponseEntity.ok(statementService.reopenStatement(user.getId(), statementId));
    }

    @PostMapping("/statements/{statementId}/pay")
    public ResponseEntity<CreditCardStatementDetailResponse> payStatement(
            @PathVariable("statementId") Long statementId,
            @Valid @RequestBody PayCreditCardStatementRequest request,
            Authentication authentication) {
        User user = (User) authentication.getPrincipal();
        return ResponseEntity.ok(
                statementService.payStatement(user.getId(), statementId, request));
    }

    @PostMapping("/statements/{statementId}/link-payment")
    public ResponseEntity<CreditCardStatementDetailResponse> linkPayment(
            @PathVariable("statementId") Long statementId,
            @Valid @RequestBody LinkStatementPaymentRequest request,
            Authentication authentication) {
        User user = (User) authentication.getPrincipal();
        return ResponseEntity.ok(
                statementService.linkPayment(user.getId(), statementId, request));
    }

    @DeleteMapping("/statements/{statementId}/payments/{paymentId}")
    public ResponseEntity<CreditCardStatementDetailResponse> unlinkPayment(
            @PathVariable("statementId") Long statementId,
            @PathVariable("paymentId") Long paymentId,
            Authentication authentication) {
        User user = (User) authentication.getPrincipal();
        return ResponseEntity.ok(
                statementService.unlinkPayment(user.getId(), statementId, paymentId));
    }

    @GetMapping("/statements/{statementId}/candidate-payments")
    public ResponseEntity<List<TransactionResponse>> findCandidatePayments(
            @PathVariable("statementId") Long statementId, Authentication authentication) {
        User user = (User) authentication.getPrincipal();
        return ResponseEntity.ok(statementService.findCandidatePayments(user.getId(), statementId));
    }
}
