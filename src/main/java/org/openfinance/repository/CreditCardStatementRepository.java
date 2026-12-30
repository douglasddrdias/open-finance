package org.openfinance.repository;

import java.util.List;
import java.util.Optional;
import org.openfinance.entity.CreditCardStatement;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface CreditCardStatementRepository extends JpaRepository<CreditCardStatement, Long> {

    List<CreditCardStatement> findByUserIdAndAccountIdOrderByReferenceMonthDesc(
            Long userId, Long accountId);

    Optional<CreditCardStatement> findByUserIdAndAccountIdAndReferenceMonth(
            Long userId, Long accountId, String referenceMonth);

    Optional<CreditCardStatement> findByIdAndUserId(Long id, Long userId);

    List<CreditCardStatement>
            findByUserIdAndAccountIdAndReferenceMonthBetweenOrderByReferenceMonthAsc(
                    Long userId, Long accountId, String fromMonth, String toMonth);
}
