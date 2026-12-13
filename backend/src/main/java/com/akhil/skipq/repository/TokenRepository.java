package com.akhil.skipq.repository;

import com.akhil.skipq.entity.Token;
import com.akhil.skipq.entity.TokenStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface TokenRepository extends JpaRepository<Token, Long> {

    boolean existsByUserIdAndServiceCounterIdAndStatusIn(
            Long userId,
            Long serviceId,
            Collection<TokenStatus> statuses
    );

    boolean existsByServiceCounterIdAndStatusIn(
            Long serviceId,
            Collection<TokenStatus> statuses
    );

    long countByServiceCounterIdAndStatusAndTokenNumberLessThan(
            Long serviceId,
            TokenStatus status,
            Integer tokenNumber
    );

    long countByServiceCounterIdAndStatus(Long serviceId, TokenStatus status);

    boolean existsByServiceCounterIdAndStatus(Long serviceId, TokenStatus status);

    @EntityGraph(attributePaths = {"serviceCounter", "user"})
    List<Token> findByServiceCounterIdAndStatusOrderByCalledAtAscTokenNumberAsc(
            Long serviceId,
            TokenStatus status
    );

    @EntityGraph(attributePaths = {"serviceCounter", "user"})
    Optional<Token> findWithDetailsById(Long id);

    @Query(
            value = """
                    SELECT * FROM token
                    WHERE service_id = :serviceId AND status = 'WAITING'
                    ORDER BY token_number ASC
                    LIMIT 1
                    FOR UPDATE SKIP LOCKED
                    """,
            nativeQuery = true
    )
    Optional<Token> findNextWaitingForUpdate(@Param("serviceId") Long serviceId);
}
