package com.akhil.skipq.service;

import com.akhil.skipq.dto.CallNextResponse;
import com.akhil.skipq.dto.ServiceQueueResponse;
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
                .filter(ServiceCounter::isActive)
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
     * Locks the service row, ensures no token is currently SERVING, picks the lowest-numbered
     * WAITING token using FOR UPDATE SKIP LOCKED, transitions it to SERVING, and sets calledAt.
     */
    @Transactional
    public CallNextResponse callNext(Long serviceId) {
        serviceCounterRepository.findByIdForUpdate(serviceId)
                .filter(ServiceCounter::isActive)
                .orElseThrow(() -> new ResourceNotFoundException("Service not found"));

        if (tokenRepository.existsByServiceCounterIdAndStatus(serviceId, TokenStatus.SERVING)) {
            throw new InvalidTokenStateException("A token is already being served for this service");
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

    /**
     * Returns all SERVING tokens and the WAITING token count for the given service.
     */
    @Transactional(readOnly = true)
    public ServiceQueueResponse getServiceQueue(Long serviceId) {
        ServiceCounter serviceCounter = serviceCounterRepository.findById(serviceId)
                .filter(ServiceCounter::isActive)
                .orElseThrow(() -> new ResourceNotFoundException("Service not found"));

        List<TokenResponse> servingTokens = tokenRepository
                .findByServiceCounterIdAndStatusOrderByCalledAtAscTokenNumberAsc(serviceId, TokenStatus.SERVING)
                .stream()
                .map(this::toTokenResponse)
                .toList();

        long waitingCount = tokenRepository.countByServiceCounterIdAndStatus(serviceId, TokenStatus.WAITING);
        return new ServiceQueueResponse(
                serviceCounter.getId(),
                serviceCounter.getName(),
                servingTokens,
                waitingCount
        );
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
