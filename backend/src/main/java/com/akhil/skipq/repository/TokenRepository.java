package com.akhil.skipq.repository;

import com.akhil.skipq.entity.Token;
import com.akhil.skipq.entity.TokenStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.Optional;

@Repository
public interface TokenRepository extends JpaRepository<Token, Long> {

    boolean existsByUserIdAndServiceCounterIdAndStatusIn(
            Long userId,
            Long serviceId,
            Collection<TokenStatus> statuses
    );

    long countByServiceCounterIdAndStatusAndTokenNumberLessThan(
            Long serviceId,
            TokenStatus status,
            Integer tokenNumber
    );

    @EntityGraph(attributePaths = {"serviceCounter", "user"})
    Optional<Token> findWithDetailsById(Long id);
}
