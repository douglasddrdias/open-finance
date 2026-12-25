package org.openfinance.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import org.openfinance.converter.EncryptedBigDecimalConverter;

/** Monthly billing statement for a credit card account. */
@Entity
@Table(
        name = "credit_card_statements",
        uniqueConstraints = {
            @UniqueConstraint(
                    name = "uk_cc_statements_account_month",
                    columnNames = {"account_id", "reference_month"})
        },
        indexes = {
            @Index(name = "idx_cc_statements_user_account", columnList = "user_id,account_id"),
            @Index(
                    name = "idx_cc_statements_account_month",
                    columnList = "account_id,reference_month"),
            @Index(name = "idx_cc_statements_status", columnList = "user_id,status")
        })
@Data
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class CreditCardStatement {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotNull
    @Column(name = "user_id", nullable = false)
    private Long userId;

    @NotNull
    @Column(name = "account_id", nullable = false)
    private Long accountId;

    /** Billing reference month in YYYY-MM format (e.g., "2027-01"). */
    @NotNull
    @Column(name = "reference_month", nullable = false, length = 7)
    private String referenceMonth;

    @NotNull
    @Column(name = "period_start", nullable = false)
    private LocalDate periodStart;

    @NotNull
    @Column(name = "period_end", nullable = false)
    private LocalDate periodEnd;

    @NotNull
    @Column(name = "closing_date", nullable = false)
    private LocalDate closingDate;

    @NotNull
    @Column(name = "due_date", nullable = false)
    private LocalDate dueDate;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private CreditCardStatementStatus status = CreditCardStatementStatus.OPEN;

    /** Optional total declared by an imported statement (PDF/XLSX/OFX). */
    @Column(name = "declared_total", length = 512)
    @Convert(converter = EncryptedBigDecimalConverter.class)
    private BigDecimal declaredTotal;

    @Column(name = "import_session_id")
    private Long importSessionId;

    @Column(name = "closed_at")
    private LocalDateTime closedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
