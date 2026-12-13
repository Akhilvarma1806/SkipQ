package com.akhil.skipq;

import com.akhil.skipq.dto.CallNextResponse;
import com.akhil.skipq.dto.TokenResponse;
import com.akhil.skipq.entity.Role;
import com.akhil.skipq.entity.ServiceCounter;
import com.akhil.skipq.entity.Token;
import com.akhil.skipq.entity.TokenStatus;
import com.akhil.skipq.entity.User;
import com.akhil.skipq.exception.InvalidTokenStateException;
import com.akhil.skipq.repository.ServiceCounterRepository;
import com.akhil.skipq.repository.TokenRepository;
import com.akhil.skipq.repository.UserRepository;
import com.akhil.skipq.service.TokenService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
class StaffActionsPostgresIntegrationTest {

    @Autowired
    private TokenService tokenService;

    @Autowired
    private ServiceCounterRepository serviceCounterRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TokenRepository tokenRepository;

    private Long createdServiceId;
    private List<Long> createdUserIds = List.of();

    @AfterEach
    void cleanup() {
        if (createdServiceId != null) {
            List<Token> tokens = tokenRepository.findAll().stream()
                    .filter(t -> t.getServiceCounter().getId().equals(createdServiceId))
                    .toList();
            tokenRepository.deleteAllInBatch(tokens);
            serviceCounterRepository.deleteById(createdServiceId);
            createdServiceId = null;
        }
        if (!createdUserIds.isEmpty()) {
            userRepository.deleteAllByIdInBatch(createdUserIds);
            createdUserIds = List.of();
        }
    }

    @Test
    void simultaneousCallNextRequestsClaimDifferentTokensAndReturnEmptyAfterQueueDrains() throws Exception {
        ServiceCounter service = new ServiceCounter();
        service.setName("Concurrent Test Counter " + UUID.randomUUID());
        service.setAvgMinutes(5);
        service.setLastTokenNumber(0);
        service = serviceCounterRepository.save(service);
        createdServiceId = service.getId();

        User user1 = saveCustomer("user1-" + UUID.randomUUID() + "@example.com");
        User user2 = saveCustomer("user2-" + UUID.randomUUID() + "@example.com");
        createdUserIds = List.of(user1.getId(), user2.getId());

        TokenResponse joined1 = tokenService.joinQueue(user1.getId(), createdServiceId);
        TokenResponse joined2 = tokenService.joinQueue(user2.getId(), createdServiceId);
        assertEquals(1, joined1.tokenNumber());
        assertEquals(2, joined2.tokenNumber());

        CyclicBarrier barrier = new CyclicBarrier(2);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Callable<CallNextResponse> task = () -> {
                barrier.await(5, TimeUnit.SECONDS);
                return tokenService.callNext(createdServiceId);
            };

            Future<CallNextResponse> future1 = pool.submit(task);
            Future<CallNextResponse> future2 = pool.submit(task);

            CallNextResponse response1 = future1.get(10, TimeUnit.SECONDS);
            CallNextResponse response2 = future2.get(10, TimeUnit.SECONDS);

            assertTrue(response1.called());
            assertTrue(response2.called());
            assertNotNull(response1.token());
            assertNotNull(response2.token());
            assertNotEquals(response1.token().id(), response2.token().id());
            assertEquals(
                    Set.of(1, 2),
                    Set.of(response1.token().tokenNumber(), response2.token().tokenNumber())
            );
            assertEquals(TokenStatus.SERVING, response1.token().status());
            assertEquals(TokenStatus.SERVING, response2.token().status());
            assertNotNull(response1.token().calledAt());
            assertNotNull(response2.token().calledAt());
        }

        CallNextResponse emptyResponse = tokenService.callNext(createdServiceId);
        assertFalse(emptyResponse.called());
        assertNull(emptyResponse.token());
    }

    @Test
    void updateTokenStatusTransitionsServingToCompletedOrSkippedAndRejectsOthers() {
        ServiceCounter service = new ServiceCounter();
        service.setName("Transition Test Counter " + UUID.randomUUID());
        service.setAvgMinutes(8);
        service.setLastTokenNumber(0);
        service = serviceCounterRepository.save(service);
        createdServiceId = service.getId();

        User user1 = saveCustomer("u1-" + UUID.randomUUID() + "@example.com");
        User user2 = saveCustomer("u2-" + UUID.randomUUID() + "@example.com");
        createdUserIds = List.of(user1.getId(), user2.getId());

        TokenResponse waiting1 = tokenService.joinQueue(user1.getId(), createdServiceId);
        TokenResponse waiting2 = tokenService.joinQueue(user2.getId(), createdServiceId);

        assertThrows(InvalidTokenStateException.class,
                () -> tokenService.updateTokenStatus(waiting1.id(), TokenStatus.COMPLETED));

        CallNextResponse called1 = tokenService.callNext(createdServiceId);
        assertEquals(waiting1.id(), called1.token().id());

        assertThrows(InvalidTokenStateException.class,
                () -> tokenService.updateTokenStatus(waiting1.id(), TokenStatus.WAITING));

        TokenResponse completed = tokenService.updateTokenStatus(waiting1.id(), TokenStatus.COMPLETED);
        assertEquals(TokenStatus.COMPLETED, completed.status());
        assertNotNull(completed.completedAt());

        assertThrows(InvalidTokenStateException.class,
                () -> tokenService.updateTokenStatus(waiting1.id(), TokenStatus.SKIPPED));

        CallNextResponse called2 = tokenService.callNext(createdServiceId);
        assertEquals(waiting2.id(), called2.token().id());

        TokenResponse skipped = tokenService.updateTokenStatus(waiting2.id(), TokenStatus.SKIPPED);
        assertEquals(TokenStatus.SKIPPED, skipped.status());
        assertNotNull(skipped.completedAt());

        Token persisted = tokenRepository.findById(waiting2.id()).orElseThrow();
        assertEquals(TokenStatus.SKIPPED, persisted.getStatus());
        assertNotNull(persisted.getCalledAt());
        assertNotNull(persisted.getCompletedAt());
    }

    private User saveCustomer(String email) {
        User u = new User();
        u.setName("Test Customer");
        u.setEmail(email);
        u.setPasswordHash("$2a$10$dummyhashfortestingonly1234567890123456789012");
        u.setRole(Role.CUSTOMER);
        return userRepository.save(u);
    }
}
