package org.openfinance.repository;

import java.util.List;
import java.util.Optional;
import org.openfinance.entity.CreditCardStatementPayment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface CreditCardStatementPaymentRepository
        extends JpaRepository<CreditCardStatementPayment, Long> {

    List<CreditCardStatementPayment> findByStatementIdOrderByCreatedAtAsc(Long statementId);

    List<CreditCardStatementPayment> findByStatementIdIn(List<Long> statementIds);

    Optional<CreditCardStatementPayment> findByIdAndUserId(Long id, Long userId);

    boolean existsByStatementIdAndTransactionId(Long statementId, Long transactionId);

    List<CreditCardStatementPayment> findByTransactionId(Long transactionId);
}
