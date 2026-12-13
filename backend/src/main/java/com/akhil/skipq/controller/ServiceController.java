package com.akhil.skipq.controller;

import com.akhil.skipq.dto.CallNextResponse;
import com.akhil.skipq.dto.CreateServiceRequest;
import com.akhil.skipq.dto.ServiceQueueResponse;
import com.akhil.skipq.dto.ServiceResponse;
import com.akhil.skipq.dto.UpdateServiceRequest;
import com.akhil.skipq.service.ServiceCounterService;
import com.akhil.skipq.service.TokenService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/services")
@RequiredArgsConstructor
public class ServiceController {

    private final ServiceCounterService serviceCounterService;
    private final TokenService tokenService;

    @GetMapping
    public ResponseEntity<List<ServiceResponse>> listServices() {
        return ResponseEntity.ok(serviceCounterService.listServices());
    }

    @PostMapping
    @PreAuthorize("hasRole('STAFF')")
    public ResponseEntity<ServiceResponse> createService(@Valid @RequestBody CreateServiceRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(serviceCounterService.createService(request));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('STAFF')")
    public ResponseEntity<ServiceResponse> updateService(
            @PathVariable Long id,
            @Valid @RequestBody UpdateServiceRequest request
    ) {
        return ResponseEntity.ok(serviceCounterService.updateService(id, request));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('STAFF')")
    public ResponseEntity<Void> deleteService(@PathVariable Long id) {
        serviceCounterService.deleteService(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/call-next")
    @PreAuthorize("hasRole('STAFF')")
    public ResponseEntity<CallNextResponse> callNext(@PathVariable Long id) {
        return ResponseEntity.ok(tokenService.callNext(id));
    }

    @GetMapping("/{id}/queue")
    @PreAuthorize("hasRole('STAFF')")
    public ResponseEntity<ServiceQueueResponse> getServiceQueue(@PathVariable Long id) {
        return ResponseEntity.ok(tokenService.getServiceQueue(id));
    }
}
