package com.akhil.skipq.service;

import com.akhil.skipq.dto.TokenResponse;
import com.akhil.skipq.entity.Role;
import com.akhil.skipq.entity.ServiceCounter;
import com.akhil.skipq.entity.Token;
import com.akhil.skipq.entity.TokenStatus;
import com.akhil.skipq.entity.User;
import com.akhil.skipq.exception.ActiveTokenExistsException;
import com.akhil.skipq.exception.ForbiddenException;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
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
