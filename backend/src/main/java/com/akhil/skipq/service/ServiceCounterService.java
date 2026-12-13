package com.akhil.skipq.service;

import com.akhil.skipq.dto.ServiceResponse;
import com.akhil.skipq.repository.ServiceCounterRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class ServiceCounterService {

    private final ServiceCounterRepository serviceCounterRepository;

    @Transactional(readOnly = true)
    public List<ServiceResponse> listServices() {
        return serviceCounterRepository.findAll(Sort.by(Sort.Direction.ASC, "id"))
                .stream()
                .map(ServiceResponse::from)
                .toList();
    }
}
