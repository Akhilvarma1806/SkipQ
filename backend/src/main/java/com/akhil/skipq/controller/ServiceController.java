package com.akhil.skipq.controller;

import com.akhil.skipq.dto.ServiceResponse;
import com.akhil.skipq.service.ServiceCounterService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/services")
@RequiredArgsConstructor
public class ServiceController {

    private final ServiceCounterService serviceCounterService;

    @GetMapping
    public ResponseEntity<List<ServiceResponse>> listServices() {
        return ResponseEntity.ok(serviceCounterService.listServices());
    }
}
