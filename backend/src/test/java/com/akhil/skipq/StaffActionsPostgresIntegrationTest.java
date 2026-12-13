package com.akhil.skipq;

import com.akhil.skipq.dto.CallNextResponse;
import com.akhil.skipq.dto.CreateServiceRequest;
import com.akhil.skipq.dto.ServiceQueueResponse;
import com.akhil.skipq.dto.ServiceResponse;
import com.akhil.skipq.dto.TokenResponse;
import com.akhil.skipq.dto.UpdateServiceRequest;
import com.akhil.skipq.entity.Role;
import com.akhil.skipq.entity.ServiceCounter;
import com.akhil.skipq.entity.Token;
import com.akhil.skipq.entity.TokenStatus;
import com.akhil.skipq.entity.User;
import com.akhil.skipq.exception.ActiveServiceTokensException;
import com.akhil.skipq.exception.DuplicateServiceNameException;
import com.akhil.skipq.exception.InvalidTokenStateException;
import com.akhil.skipq.exception.ResourceNotFoundException;
import com.akhil.skipq.repository.ServiceCounterRepository;
import com.akhil.skipq.repository.TokenRepository;
import com.akhil.skipq.repository.UserRepository;
import com.akhil.skipq.service.ServiceCounterService;
import com.akhil.skipq.service.TokenService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
class StaffActionsPostgresIntegrationTest {

    @Autowired
    private TokenService tokenService;

    @Autowired
    private ServiceCounterService serviceCounterService;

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
    void simultaneousCallNextRequestsAllowOneSuccessAndOneConflict() throws Exception {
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
        List<CallNextResponse> successes = new ArrayList<>();
        List<Throwable> conflicts = new ArrayList<>();

        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Callable<CallNextResponse> task = () -> {
                barrier.await(5, TimeUnit.SECONDS);
                return tokenService.callNext(createdServiceId);
            };

            Future<CallNextResponse> future1 = pool.submit(task);
            Future<CallNextResponse> future2 = pool.submit(task);

            for (Future<CallNextResponse> future : List.of(future1, future2)) {
                try {
                    successes.add(future.get(10, TimeUnit.SECONDS));
                } catch (ExecutionException ex) {
                    conflicts.add(ex.getCause());
                }
            }
        }

        assertEquals(1, successes.size());
        assertEquals(1, conflicts.size());
        assertInstanceOf(InvalidTokenStateException.class, conflicts.get(0));

        CallNextResponse winner = successes.get(0);
        assertTrue(winner.called());
        assertNotNull(winner.token());
        assertEquals(1, winner.token().tokenNumber());
        assertEquals(TokenStatus.SERVING, winner.token().status());
        assertNotNull(winner.token().calledAt());

        ServiceQueueResponse queue = tokenService.getServiceQueue(createdServiceId);
        assertEquals(1, queue.servingTokens().size());
        assertEquals(1L, queue.waitingCount());

        tokenService.updateTokenStatus(winner.token().id(), TokenStatus.COMPLETED);

        CallNextResponse secondCall = tokenService.callNext(createdServiceId);
        assertTrue(secondCall.called());
        assertEquals(2, secondCall.token().tokenNumber());

        tokenService.updateTokenStatus(secondCall.token().id(), TokenStatus.SKIPPED);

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

    @Test
    void createServiceEnforcesCaseInsensitiveUniquenessInPostgres() {
        String uniqueName = "Clinic-" + UUID.randomUUID();
        ServiceResponse created = serviceCounterService.createService(new CreateServiceRequest(uniqueName, 12));
        createdServiceId = created.id();

        ServiceCounter stored = serviceCounterRepository.findById(createdServiceId).orElseThrow();
        assertEquals(0, stored.getLastTokenNumber());

        assertThrows(DuplicateServiceNameException.class,
                () -> serviceCounterService.createService(new CreateServiceRequest(uniqueName.toLowerCase(), 15)));

        ServiceCounter duplicate = new ServiceCounter();
        duplicate.setName(uniqueName.toUpperCase());
        duplicate.setAvgMinutes(15);
        duplicate.setLastTokenNumber(0);
        assertThrows(DataIntegrityViolationException.class, () -> serviceCounterRepository.saveAndFlush(duplicate));
    }

    @Test
    void updateAndSoftDeleteServiceEnforcesActiveTokensAndHidesInactiveInPostgres() {
        String name = "Dental-" + UUID.randomUUID();
        ServiceResponse created = serviceCounterService.createService(new CreateServiceRequest(name, 15));
        createdServiceId = created.id();

        ServiceResponse updated = serviceCounterService.updateService(
                createdServiceId, new UpdateServiceRequest(name + "-Updated", 20));
        assertEquals(name + "-Updated", updated.name());
        assertEquals(20, updated.avgMinutes());

        User user = saveCustomer("del-" + UUID.randomUUID() + "@example.com");
        createdUserIds = List.of(user.getId());

        TokenResponse token = tokenService.joinQueue(user.getId(), createdServiceId);
        assertThrows(ActiveServiceTokensException.class, () -> serviceCounterService.deleteService(createdServiceId));

        tokenService.callNext(createdServiceId);
        assertThrows(ActiveServiceTokensException.class, () -> serviceCounterService.deleteService(createdServiceId));

        tokenService.updateTokenStatus(token.id(), TokenStatus.COMPLETED);
        serviceCounterService.deleteService(createdServiceId);

        assertFalse(serviceCounterRepository.findById(createdServiceId).orElseThrow().isActive());
        assertTrue(serviceCounterService.listServices().stream().noneMatch(s -> s.id().equals(createdServiceId)));
        assertThrows(ResourceNotFoundException.class, () -> tokenService.joinQueue(user.getId(), createdServiceId));
        assertThrows(ResourceNotFoundException.class, () -> tokenService.callNext(createdServiceId));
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
