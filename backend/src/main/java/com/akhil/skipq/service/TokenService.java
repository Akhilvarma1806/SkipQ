package com.akhil.skipq.service;

import com.akhil.skipq.dto.CallNextResponse;
import com.akhil.skipq.dto.TokenResponse;
import com.akhil.skipq.entity.ServiceCounter;
import com.akhil.skipq.entity.Token;
import com.akhil.skipq.entity.TokenStatus;
import com.akhil.skipq.entity.User;
import com.akhil.skipq.exception.ActiveTokenExistsException;
import com.akhil.skipq.exception.ForbiddenException;
import com.akhil.skipq.exception.InvalidTokenStateException;
import com.akhil.skipq.exception.ResourceNotFoundException;
import com.akhil.skipq.repository.ServiceCounterRepository;
import com.akhil.skipq.repository.TokenRepository;
import com.akhil.skipq.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Service
@RequiredArgsConstructor
public class TokenService {

    private static final List<TokenStatus> ACTIVE_STATUSES = List.of(TokenStatus.WAITING, TokenStatus.SERVING);

    private final TokenRepository tokenRepository;
    private final ServiceCounterRepository serviceCounterRepository;
    private final UserRepository userRepository;

    /**
     * Locks the target service row, allocates the next token number, and creates a WAITING token
     * if the user does not already hold an active (WAITING or SERVING) token for that service.
     */
    @Transactional
    public TokenResponse joinQueue(Long userId, Long serviceId) {
        ServiceCounter serviceCounter = serviceCounterRepository.findByIdForUpdate(serviceId)
                .orElseThrow(() -> new ResourceNotFoundException("Service not found"));

        if (tokenRepository.existsByUserIdAndServiceCounterIdAndStatusIn(userId, serviceId, ACTIVE_STATUSES)) {
            throw new ActiveTokenExistsException("You already have an active token for this service");
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        int nextTokenNumber = serviceCounter.getLastTokenNumber() + 1;
        serviceCounter.setLastTokenNumber(nextTokenNumber);
        serviceCounterRepository.save(serviceCounter);

        Token token = new Token();
        token.setServiceCounter(serviceCounter);
        token.setUser(user);
        token.setTokenNumber(nextTokenNumber);
        token.setStatus(TokenStatus.WAITING);
        token.setCreatedAt(Instant.now());

        Token saved = tokenRepository.save(token);
        return toTokenResponse(saved);
    }

    @Transactional(readOnly = true)
    public TokenResponse getToken(Long tokenId, Long currentUserId) {
        Token token = tokenRepository.findWithDetailsById(tokenId)
                .orElseThrow(() -> new ResourceNotFoundException("Token not found"));

        if (!token.getUser().getId().equals(currentUserId)) {
            throw new ForbiddenException("You do not have permission to view this token");
        }

        return toTokenResponse(token);
    }

    /**
     * Picks the lowest-numbered WAITING token for the service using FOR UPDATE SKIP LOCKED,
     * transitions it to SERVING, and sets calledAt.
     */
    @Transactional
    public CallNextResponse callNext(Long serviceId) {
        if (!serviceCounterRepository.existsById(serviceId)) {
            throw new ResourceNotFoundException("Service not found");
        }

        return tokenRepository.findNextWaitingForUpdate(serviceId)
                .map(token -> {
                    token.setStatus(TokenStatus.SERVING);
                    token.setCalledAt(Instant.now());
                    Token saved = tokenRepository.save(token);
                    return CallNextResponse.called(toTokenResponse(saved));
                })
                .orElseGet(CallNextResponse::empty);
    }

    /**
     * Transitions a SERVING token to COMPLETED or SKIPPED and sets completedAt.
     */
    @Transactional
    public TokenResponse updateTokenStatus(Long tokenId, TokenStatus targetStatus) {
        Token token = tokenRepository.findWithDetailsById(tokenId)
                .orElseThrow(() -> new ResourceNotFoundException("Token not found"));

        if (token.getStatus() != TokenStatus.SERVING
                || (targetStatus != TokenStatus.COMPLETED && targetStatus != TokenStatus.SKIPPED)) {
            throw new InvalidTokenStateException("Only SERVING tokens can transition to COMPLETED or SKIPPED");
        }

        token.setStatus(targetStatus);
        token.setCompletedAt(Instant.now());
        Token saved = tokenRepository.save(token);
        return toTokenResponse(saved);
    }

    private TokenResponse toTokenResponse(Token token) {
        long peopleAhead = 0L;
        if (token.getStatus() == TokenStatus.WAITING) {
            peopleAhead = tokenRepository.countByServiceCounterIdAndStatusAndTokenNumberLessThan(
                    token.getServiceCounter().getId(),
                    TokenStatus.WAITING,
                    token.getTokenNumber()
            );
        }
        long estimatedWaitMinutes = peopleAhead * token.getServiceCounter().getAvgMinutes();
        return TokenResponse.from(token, peopleAhead, estimatedWaitMinutes);
    }
}
