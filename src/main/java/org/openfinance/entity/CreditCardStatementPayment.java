package org.openfinance.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.openfinance.converter.EncryptedBigDecimalConverter;

/** Links a payment transaction (e.g. checking-to-card TRANSFER) to a credit card statement. */
@Entity
@Table(
        name = "credit_card_statement_payments",
        uniqueConstraints = {
            @UniqueConstraint(
                    name = "uk_cc_stmt_payments_stmt_tx",
                    columnNames = {"statement_id", "transaction_id"})
        },
        indexes = {
            @Index(name = "idx_cc_stmt_payments_statement", columnList = "statement_id"),
            @Index(name = "idx_cc_stmt_payments_transaction", columnList = "transaction_id")
        })
@Data
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class CreditCardStatementPayment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotNull
    @Column(name = "user_id", nullable = false)
    private Long userId;

    @NotNull
    @Column(name = "statement_id", nullable = false)
    private Long statementId;

    @NotNull
    @Column(name = "transaction_id", nullable = false)
    private Long transactionId;

    @NotNull
    @Column(name = "amount_applied", nullable = false, length = 512)
    @Convert(converter = EncryptedBigDecimalConverter.class)
    private BigDecimal amountApplied;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;
}
