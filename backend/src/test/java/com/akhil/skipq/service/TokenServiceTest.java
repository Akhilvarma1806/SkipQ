package com.akhil.skipq.service;

import com.akhil.skipq.dto.CallNextResponse;
import com.akhil.skipq.dto.ServiceQueueResponse;
import com.akhil.skipq.dto.TokenResponse;
import com.akhil.skipq.entity.Role;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TokenServiceTest {

    @Mock
    private TokenRepository tokenRepository;

    @Mock
    private ServiceCounterRepository serviceCounterRepository;

    @Mock
    private UserRepository userRepository;

    private TokenService tokenService;

    @BeforeEach
    void setUp() {
        tokenService = new TokenService(tokenRepository, serviceCounterRepository, userRepository);
    }

    @Test
    void joinQueueLocksServiceIncrementsLastTokenNumberAndSavesWaitingToken() {
        ServiceCounter service = serviceCounter(1L, "General Consultation", 10, 4);
        User user = user(7L, Role.CUSTOMER);

        when(serviceCounterRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(service));
        when(tokenRepository.existsByUserIdAndServiceCounterIdAndStatusIn(
                7L, 1L, List.of(TokenStatus.WAITING, TokenStatus.SERVING)))
                .thenReturn(false);
        when(userRepository.findById(7L)).thenReturn(Optional.of(user));
        when(serviceCounterRepository.save(service)).thenReturn(service);
        when(tokenRepository.save(any(Token.class))).thenAnswer(invocation -> {
            Token t = invocation.getArgument(0);
            t.setId(99L);
            return t;
        });
        when(tokenRepository.countByServiceCounterIdAndStatusAndTokenNumberLessThan(1L, TokenStatus.WAITING, 5))
                .thenReturn(2L);

        TokenResponse response = tokenService.joinQueue(7L, 1L);

        InOrder order = inOrder(serviceCounterRepository, tokenRepository);
        order.verify(serviceCounterRepository).findByIdForUpdate(1L);
        order.verify(tokenRepository).existsByUserIdAndServiceCounterIdAndStatusIn(
                7L, 1L, List.of(TokenStatus.WAITING, TokenStatus.SERVING));
        order.verify(serviceCounterRepository).save(service);
        order.verify(tokenRepository).save(any(Token.class));

        assertEquals(5, service.getLastTokenNumber());
        assertEquals(99L, response.id());
        assertEquals(1L, response.serviceId());
        assertEquals("General Consultation", response.serviceName());
        assertEquals(5, response.tokenNumber());
        assertEquals(TokenStatus.WAITING, response.status());
        assertEquals(2L, response.peopleAhead());
        assertEquals(20L, response.estimatedWaitMinutes());
        assertNotNull(response.createdAt());
    }

    @Test
    void joinQueueRejectsSecondWaitingOrServingTokenForSameUserAndService() {
        ServiceCounter service = serviceCounter(1L, "Billing", 5, 3);
        when(serviceCounterRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(service));
        when(tokenRepository.existsByUserIdAndServiceCounterIdAndStatusIn(
                7L, 1L, List.of(TokenStatus.WAITING, TokenStatus.SERVING)))
                .thenReturn(true);

        assertThrows(ActiveTokenExistsException.class, () -> tokenService.joinQueue(7L, 1L));

        assertEquals(3, service.getLastTokenNumber());
        verify(serviceCounterRepository, never()).save(any());
        verify(tokenRepository, never()).save(any());
    }

    @Test
    void joinQueueThrowsNotFoundWhenServiceDoesNotExist() {
        when(serviceCounterRepository.findByIdForUpdate(999L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> tokenService.joinQueue(7L, 999L));
    }

    @Test
    void getTokenReturnsWaitCalculationForOwnerWhenWaiting() {
        ServiceCounter service = serviceCounter(2L, "Billing", 5, 8);
        User owner = user(7L, Role.CUSTOMER);
        Token token = token(15L, service, owner, 8, TokenStatus.WAITING);

        when(tokenRepository.findWithDetailsById(15L)).thenReturn(Optional.of(token));
        when(tokenRepository.countByServiceCounterIdAndStatusAndTokenNumberLessThan(2L, TokenStatus.WAITING, 8))
                .thenReturn(3L);

        TokenResponse response = tokenService.getToken(15L, 7L);

        assertEquals(15L, response.id());
        assertEquals(8, response.tokenNumber());
        assertEquals(TokenStatus.WAITING, response.status());
        assertEquals(3L, response.peopleAhead());
        assertEquals(15L, response.estimatedWaitMinutes());
    }

    @Test
    void getTokenReturnsZeroWaitWhenNotWaiting() {
        ServiceCounter service = serviceCounter(2L, "Billing", 5, 8);
        User owner = user(7L, Role.CUSTOMER);
        Token token = token(15L, service, owner, 8, TokenStatus.SERVING);

        when(tokenRepository.findWithDetailsById(15L)).thenReturn(Optional.of(token));

        TokenResponse response = tokenService.getToken(15L, 7L);

        assertEquals(0L, response.peopleAhead());
        assertEquals(0L, response.estimatedWaitMinutes());
        verify(tokenRepository, never()).countByServiceCounterIdAndStatusAndTokenNumberLessThan(any(), any(), any());
    }

    @Test
    void getTokenRejectsNonOwner() {
        ServiceCounter service = serviceCounter(2L, "Billing", 5, 8);
        User owner = user(7L, Role.CUSTOMER);
        Token token = token(15L, service, owner, 8, TokenStatus.WAITING);

        when(tokenRepository.findWithDetailsById(15L)).thenReturn(Optional.of(token));

        assertThrows(ForbiddenException.class, () -> tokenService.getToken(15L, 8L));
    }

    @Test
    void getTokenThrowsNotFoundWhenMissing() {
        when(tokenRepository.findWithDetailsById(404L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> tokenService.getToken(404L, 7L));
    }

    @Test
    void callNextPromotesLowestWaitingTokenToServing() {
        ServiceCounter service = serviceCounter(1L, "General Consultation", 10, 5);
        User owner = user(7L, Role.CUSTOMER);
        Token waiting = token(22L, service, owner, 3, TokenStatus.WAITING);

        when(serviceCounterRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(service));
        when(tokenRepository.existsByServiceCounterIdAndStatus(1L, TokenStatus.SERVING)).thenReturn(false);
        when(tokenRepository.findNextWaitingForUpdate(1L)).thenReturn(Optional.of(waiting));
        when(tokenRepository.save(waiting)).thenReturn(waiting);

        CallNextResponse response = tokenService.callNext(1L);

        assertTrue(response.called());
        assertNotNull(response.token());
        assertEquals(TokenStatus.SERVING, response.token().status());
        assertNotNull(response.token().calledAt());
        assertEquals(3, response.token().tokenNumber());
    }

    @Test
    void callNextRejectsWithConflictWhenTokenAlreadyServing() {
        ServiceCounter service = serviceCounter(1L, "General Consultation", 10, 5);
        when(serviceCounterRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(service));
        when(tokenRepository.existsByServiceCounterIdAndStatus(1L, TokenStatus.SERVING)).thenReturn(true);

        assertThrows(InvalidTokenStateException.class, () -> tokenService.callNext(1L));

        verify(tokenRepository, never()).findNextWaitingForUpdate(any());
        verify(tokenRepository, never()).save(any());
    }

    @Test
    void callNextReturnsEmptyResponseWhenQueueIsEmpty() {
        ServiceCounter service = serviceCounter(1L, "General Consultation", 10, 5);
        when(serviceCounterRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(service));
        when(tokenRepository.existsByServiceCounterIdAndStatus(1L, TokenStatus.SERVING)).thenReturn(false);
        when(tokenRepository.findNextWaitingForUpdate(1L)).thenReturn(Optional.empty());

        CallNextResponse response = tokenService.callNext(1L);

        assertFalse(response.called());
        assertEquals("No waiting tokens in queue", response.message());
        assertNull(response.token());
    }

    @Test
    void callNextThrowsNotFoundWhenServiceMissing() {
        when(serviceCounterRepository.findByIdForUpdate(999L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> tokenService.callNext(999L));
    }

    @Test
    void updateTokenStatusAllowsServingToCompletedAndSkippedAndRejectsInvalidTransitions() {
        ServiceCounter service = serviceCounter(1L, "Billing", 5, 5);
        User owner = user(7L, Role.CUSTOMER);

        Token serving1 = token(10L, service, owner, 1, TokenStatus.SERVING);
        when(tokenRepository.findWithDetailsById(10L)).thenReturn(Optional.of(serving1));
        when(tokenRepository.save(serving1)).thenReturn(serving1);

        TokenResponse completed = tokenService.updateTokenStatus(10L, TokenStatus.COMPLETED);
        assertEquals(TokenStatus.COMPLETED, completed.status());
        assertNotNull(completed.completedAt());

        Token serving2 = token(11L, service, owner, 2, TokenStatus.SERVING);
        when(tokenRepository.findWithDetailsById(11L)).thenReturn(Optional.of(serving2));
        when(tokenRepository.save(serving2)).thenReturn(serving2);

        TokenResponse skipped = tokenService.updateTokenStatus(11L, TokenStatus.SKIPPED);
        assertEquals(TokenStatus.SKIPPED, skipped.status());
        assertNotNull(skipped.completedAt());

        Token waiting = token(12L, service, owner, 3, TokenStatus.WAITING);
        when(tokenRepository.findWithDetailsById(12L)).thenReturn(Optional.of(waiting));
        assertThrows(InvalidTokenStateException.class, () -> tokenService.updateTokenStatus(12L, TokenStatus.COMPLETED));

        Token serving3 = token(13L, service, owner, 4, TokenStatus.SERVING);
        when(tokenRepository.findWithDetailsById(13L)).thenReturn(Optional.of(serving3));
        assertThrows(InvalidTokenStateException.class, () -> tokenService.updateTokenStatus(13L, TokenStatus.WAITING));
    }

    @Test
    void getServiceQueueReturnsServingTokensAndWaitingCount() {
        ServiceCounter service = serviceCounter(1L, "General Consultation", 10, 5);
        User owner = user(7L, Role.CUSTOMER);
        Token serving = token(10L, service, owner, 2, TokenStatus.SERVING);

        when(serviceCounterRepository.findById(1L)).thenReturn(Optional.of(service));
        when(tokenRepository.findByServiceCounterIdAndStatusOrderByCalledAtAscTokenNumberAsc(1L, TokenStatus.SERVING))
                .thenReturn(List.of(serving));
        when(tokenRepository.countByServiceCounterIdAndStatus(1L, TokenStatus.WAITING)).thenReturn(4L);

        ServiceQueueResponse queue = tokenService.getServiceQueue(1L);

        assertEquals(1L, queue.serviceId());
        assertEquals("General Consultation", queue.serviceName());
        assertEquals(1, queue.servingTokens().size());
        assertEquals(2, queue.servingTokens().get(0).tokenNumber());
        assertEquals(4L, queue.waitingCount());

        when(serviceCounterRepository.findById(999L)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> tokenService.getServiceQueue(999L));
    }

    @Test
    void inactiveServiceIsRejectedForJoinCallNextAndQueue() {
        ServiceCounter inactive = serviceCounter(5L, "Closed Counter", 10, 0);
        inactive.setActive(false);

        when(serviceCounterRepository.findByIdForUpdate(5L)).thenReturn(Optional.of(inactive));
        when(serviceCounterRepository.findById(5L)).thenReturn(Optional.of(inactive));

        assertThrows(ResourceNotFoundException.class, () -> tokenService.joinQueue(7L, 5L));
        assertThrows(ResourceNotFoundException.class, () -> tokenService.callNext(5L));
        assertThrows(ResourceNotFoundException.class, () -> tokenService.getServiceQueue(5L));
    }

    private ServiceCounter serviceCounter(Long id, String name, int avgMinutes, int lastTokenNumber) {
        ServiceCounter s = new ServiceCounter();
        s.setId(id);
        s.setName(name);
        s.setAvgMinutes(avgMinutes);
        s.setLastTokenNumber(lastTokenNumber);
        return s;
    }

    private User user(Long id, Role role) {
        User u = new User();
        u.setId(id);
        u.setRole(role);
        return u;
    }

    private Token token(Long id, ServiceCounter service, User owner, int tokenNumber, TokenStatus status) {
        Token t = new Token();
        t.setId(id);
        t.setServiceCounter(service);
        t.setUser(owner);
        t.setTokenNumber(tokenNumber);
        t.setStatus(status);
        t.setCreatedAt(Instant.now());
        return t;
    }
}
