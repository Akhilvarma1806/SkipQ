package com.akhil.skipq.service;

import com.akhil.skipq.dto.CreateServiceRequest;
import com.akhil.skipq.dto.ServiceResponse;
import com.akhil.skipq.dto.UpdateServiceRequest;
import com.akhil.skipq.entity.ServiceCounter;
import com.akhil.skipq.entity.TokenStatus;
import com.akhil.skipq.exception.ActiveServiceTokensException;
import com.akhil.skipq.exception.DuplicateServiceNameException;
import com.akhil.skipq.exception.ResourceNotFoundException;
import com.akhil.skipq.repository.ServiceCounterRepository;
import com.akhil.skipq.repository.TokenRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ServiceCounterServiceTest {

    @Mock
    private ServiceCounterRepository serviceCounterRepository;

    @Mock
    private TokenRepository tokenRepository;

    private ServiceCounterService serviceCounterService;

    @BeforeEach
    void setUp() {
        serviceCounterService = new ServiceCounterService(serviceCounterRepository, tokenRepository);
    }

    @Test
    void listServicesReturnsOnlyActiveServices() {
        ServiceCounter active = service(1L, "Billing", 5, true);
        when(serviceCounterRepository.findByActiveTrueOrderByIdAsc()).thenReturn(List.of(active));

        List<ServiceResponse> result = serviceCounterService.listServices();

        assertEquals(1, result.size());
        assertEquals("Billing", result.get(0).name());
    }

    @Test
    void createServiceTrimsNameSetsZeroLastTokenNumberAndActiveTrue() {
        when(serviceCounterRepository.existsByNameIgnoreCase("Pharmacy")).thenReturn(false);
        when(serviceCounterRepository.saveAndFlush(any(ServiceCounter.class))).thenAnswer(invocation -> {
            ServiceCounter s = invocation.getArgument(0);
            s.setId(3L);
            return s;
        });

        ServiceResponse response = serviceCounterService.createService(new CreateServiceRequest("  Pharmacy  ", 12));

        ArgumentCaptor<ServiceCounter> captor = ArgumentCaptor.forClass(ServiceCounter.class);
        verify(serviceCounterRepository).saveAndFlush(captor.capture());
        ServiceCounter saved = captor.getValue();

        assertEquals("Pharmacy", saved.getName());
        assertEquals(12, saved.getAvgMinutes());
        assertEquals(0, saved.getLastTokenNumber());
        assertTrue(saved.isActive());

        assertEquals(3L, response.id());
        assertEquals("Pharmacy", response.name());
        assertEquals(12, response.avgMinutes());
    }

    @Test
    void createServiceRejectsDuplicateNameIgnoringCase() {
        when(serviceCounterRepository.existsByNameIgnoreCase("Billing")).thenReturn(true);

        assertThrows(DuplicateServiceNameException.class,
                () -> serviceCounterService.createService(new CreateServiceRequest("  Billing ", 5)));

        verify(serviceCounterRepository, never()).saveAndFlush(any());
    }

    @Test
    void createServiceTranslatesDatabaseUniqueViolationToDuplicateServiceNameException() {
        when(serviceCounterRepository.existsByNameIgnoreCase("Lab")).thenReturn(false);
        when(serviceCounterRepository.saveAndFlush(any(ServiceCounter.class)))
                .thenThrow(new DataIntegrityViolationException("uq_service_counter_name_lower"));

        assertThrows(DuplicateServiceNameException.class,
                () -> serviceCounterService.createService(new CreateServiceRequest("Lab", 15)));
    }

    @Test
    void updateServiceUpdatesNameAndAvgMinutesAndRejectsDuplicatesOrInactive() {
        ServiceCounter existing = service(3L, "Pharmacy", 10, true);
        when(serviceCounterRepository.findByIdForUpdate(3L)).thenReturn(Optional.of(existing));
        when(serviceCounterRepository.existsByNameIgnoreCaseAndIdNot("Express Pharmacy", 3L)).thenReturn(false);
        when(serviceCounterRepository.saveAndFlush(existing)).thenReturn(existing);

        ServiceResponse updated = serviceCounterService.updateService(3L, new UpdateServiceRequest("  Express Pharmacy ", 8));

        assertEquals("Express Pharmacy", updated.name());
        assertEquals(8, updated.avgMinutes());

        when(serviceCounterRepository.existsByNameIgnoreCaseAndIdNot("Billing", 3L)).thenReturn(true);
        assertThrows(DuplicateServiceNameException.class,
                () -> serviceCounterService.updateService(3L, new UpdateServiceRequest("Billing", 8)));

        ServiceCounter inactive = service(4L, "Old", 5, false);
        when(serviceCounterRepository.findByIdForUpdate(4L)).thenReturn(Optional.of(inactive));
        assertThrows(ResourceNotFoundException.class,
                () -> serviceCounterService.updateService(4L, new UpdateServiceRequest("New", 5)));
    }

    @Test
    void deleteServiceLocksRowChecksActiveTokensAndSoftDeletes() {
        ServiceCounter existing = service(3L, "Pharmacy", 10, true);
        when(serviceCounterRepository.findByIdForUpdate(3L)).thenReturn(Optional.of(existing));
        when(tokenRepository.existsByServiceCounterIdAndStatusIn(3L, List.of(TokenStatus.WAITING, TokenStatus.SERVING)))
                .thenReturn(true);

        assertThrows(ActiveServiceTokensException.class, () -> serviceCounterService.deleteService(3L));
        assertTrue(existing.isActive());
        verify(serviceCounterRepository, never()).save(any());

        when(tokenRepository.existsByServiceCounterIdAndStatusIn(3L, List.of(TokenStatus.WAITING, TokenStatus.SERVING)))
                .thenReturn(false);

        serviceCounterService.deleteService(3L);

        assertFalse(existing.isActive());
        verify(serviceCounterRepository).save(existing);
    }

    @Test
    void deleteServiceRejectsInactiveOrMissingService() {
        ServiceCounter inactive = service(4L, "Old", 5, false);
        when(serviceCounterRepository.findByIdForUpdate(4L)).thenReturn(Optional.of(inactive));

        assertThrows(ResourceNotFoundException.class, () -> serviceCounterService.deleteService(4L));
        verify(tokenRepository, never()).existsByServiceCounterIdAndStatusIn(any(), any());
    }

    private ServiceCounter service(Long id, String name, int avgMinutes, boolean active) {
        ServiceCounter s = new ServiceCounter();
        s.setId(id);
        s.setName(name);
        s.setAvgMinutes(avgMinutes);
        s.setLastTokenNumber(0);
        s.setActive(active);
        return s;
    }
}
