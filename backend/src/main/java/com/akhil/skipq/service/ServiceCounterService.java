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
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class ServiceCounterService {

    private static final List<TokenStatus> ACTIVE_TOKEN_STATUSES = List.of(TokenStatus.WAITING, TokenStatus.SERVING);

    private final ServiceCounterRepository serviceCounterRepository;
    private final TokenRepository tokenRepository;

    @Transactional(readOnly = true)
    public List<ServiceResponse> listServices() {
        return serviceCounterRepository.findByActiveTrueOrderByIdAsc()
                .stream()
                .map(ServiceResponse::from)
                .toList();
    }

    /**
     * Creates a new active service counter starting at lastTokenNumber = 0 and rejects
     * case-insensitive duplicate names with 409 Conflict.
     */
    @Transactional
    public ServiceResponse createService(CreateServiceRequest request) {
        String trimmedName = request.name().trim();
        if (serviceCounterRepository.existsByNameIgnoreCase(trimmedName)) {
            throw new DuplicateServiceNameException("A service with this name already exists");
        }

        ServiceCounter service = new ServiceCounter();
        service.setName(trimmedName);
        service.setAvgMinutes(request.avgMinutes());
        service.setLastTokenNumber(0);
        service.setActive(true);

        return saveServiceOrThrowDuplicate(service);
    }

    /**
     * Updates an active service's name and average minutes with duplicate-name protection.
     */
    @Transactional
    public ServiceResponse updateService(Long id, UpdateServiceRequest request) {
        ServiceCounter service = findActiveServiceForUpdate(id);
        String trimmedName = request.name().trim();
        if (serviceCounterRepository.existsByNameIgnoreCaseAndIdNot(trimmedName, id)) {
            throw new DuplicateServiceNameException("A service with this name already exists");
        }

        service.setName(trimmedName);
        service.setAvgMinutes(request.avgMinutes());
        return saveServiceOrThrowDuplicate(service);
    }

    /**
     * Locks the service row and soft-deletes it (active = false) if no WAITING or SERVING tokens exist.
     */
    @Transactional
    public void deleteService(Long id) {
        ServiceCounter service = findActiveServiceForUpdate(id);
        if (tokenRepository.existsByServiceCounterIdAndStatusIn(id, ACTIVE_TOKEN_STATUSES)) {
            throw new ActiveServiceTokensException("Cannot delete a service with WAITING or SERVING tokens");
        }

        service.setActive(false);
        serviceCounterRepository.save(service);
    }

    private ServiceCounter findActiveServiceForUpdate(Long id) {
        ServiceCounter service = serviceCounterRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Service not found"));
        if (!service.isActive()) {
            throw new ResourceNotFoundException("Service not found");
        }
        return service;
    }

    private ServiceResponse saveServiceOrThrowDuplicate(ServiceCounter service) {
        try {
            ServiceCounter saved = serviceCounterRepository.saveAndFlush(service);
            return ServiceResponse.from(saved);
        } catch (DataIntegrityViolationException ex) {
            throw new DuplicateServiceNameException("A service with this name already exists");
        }
    }
}
