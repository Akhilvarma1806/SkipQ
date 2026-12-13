package com.akhil.skipq.controller;

import com.akhil.skipq.config.SecurityConfig;
import com.akhil.skipq.dto.ServiceResponse;
import com.akhil.skipq.dto.TokenResponse;
import com.akhil.skipq.entity.Role;
import com.akhil.skipq.entity.TokenStatus;
import com.akhil.skipq.entity.User;
import com.akhil.skipq.exception.ActiveTokenExistsException;
import com.akhil.skipq.exception.ForbiddenException;
import com.akhil.skipq.exception.GlobalExceptionHandler;
import com.akhil.skipq.exception.ResourceNotFoundException;
import com.akhil.skipq.service.JwtService;
import com.akhil.skipq.service.ServiceCounterService;
import com.akhil.skipq.service.TokenService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {ServiceController.class, TokenController.class})
@Import({SecurityConfig.class, GlobalExceptionHandler.class, JwtService.class})
@TestPropertySource(properties = "app.jwt.secret=test-jwt-secret-key-at-least-32-bytes-long")
class TokenControllerSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @MockitoBean
    private ServiceCounterService serviceCounterService;

    @MockitoBean
    private TokenService tokenService;

    @Test
    void listServicesRequiresAuthAndReturnsServices() throws Exception {
        mockMvc.perform(get("/api/services"))
                .andExpect(status().isUnauthorized());

        when(serviceCounterService.listServices()).thenReturn(List.of(
                new ServiceResponse(1L, "General Consultation", 10),
                new ServiceResponse(2L, "Billing", 5)
        ));

        mockMvc.perform(get("/api/services")
                        .header("Authorization", "Bearer " + jwtFor(10L, Role.CUSTOMER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(1))
                .andExpect(jsonPath("$[0].name").value("General Consultation"))
                .andExpect(jsonPath("$[0].avgMinutes").value(10))
                .andExpect(jsonPath("$[1].id").value(2));
    }

    @Test
    void joinQueueUsesJwtUserIdAndReturnsCreated() throws Exception {
        mockMvc.perform(post("/api/tokens")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"serviceId":1}
                                """))
                .andExpect(status().isUnauthorized());

        TokenResponse created = new TokenResponse(
                100L, 1L, "General Consultation", 5, TokenStatus.WAITING, 2L, 20L, Instant.now(), null, null
        );
        when(tokenService.joinQueue(10L, 1L)).thenReturn(created);

        mockMvc.perform(post("/api/tokens")
                        .header("Authorization", "Bearer " + jwtFor(10L, Role.CUSTOMER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"serviceId":1,"userId":999}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(100))
                .andExpect(jsonPath("$.tokenNumber").value(5))
                .andExpect(jsonPath("$.status").value("WAITING"))
                .andExpect(jsonPath("$.peopleAhead").value(2))
                .andExpect(jsonPath("$.estimatedWaitMinutes").value(20));

        verify(tokenService).joinQueue(10L, 1L);
    }

    @Test
    void joinQueueValidatesInputAndMapsErrors() throws Exception {
        String token = jwtFor(10L, Role.CUSTOMER);

        mockMvc.perform(post("/api/tokens")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.serviceId").exists());

        when(tokenService.joinQueue(10L, 1L))
                .thenThrow(new ActiveTokenExistsException("You already have an active token for this service"));

        mockMvc.perform(post("/api/tokens")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"serviceId":1}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("You already have an active token for this service"));

        when(tokenService.joinQueue(10L, 999L))
                .thenThrow(new ResourceNotFoundException("Service not found"));

        mockMvc.perform(post("/api/tokens")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"serviceId":999}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Service not found"));
    }

    @Test
    void getTokenEnforcesAuthAndOwnerChecks() throws Exception {
        mockMvc.perform(get("/api/tokens/15"))
                .andExpect(status().isUnauthorized());

        TokenResponse tokenResponse = new TokenResponse(
                15L, 2L, "Billing", 8, TokenStatus.WAITING, 3L, 15L, Instant.now(), null, null
        );
        when(tokenService.getToken(15L, 10L)).thenReturn(tokenResponse);

        mockMvc.perform(get("/api/tokens/15")
                        .header("Authorization", "Bearer " + jwtFor(10L, Role.CUSTOMER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenNumber").value(8))
                .andExpect(jsonPath("$.status").value("WAITING"))
                .andExpect(jsonPath("$.peopleAhead").value(3))
                .andExpect(jsonPath("$.estimatedWaitMinutes").value(15));

        when(tokenService.getToken(15L, 20L))
                .thenThrow(new ForbiddenException("You do not have permission to view this token"));

        mockMvc.perform(get("/api/tokens/15")
                        .header("Authorization", "Bearer " + jwtFor(20L, Role.CUSTOMER)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("You do not have permission to view this token"));
    }

    private String jwtFor(Long id, Role role) {
        User user = new User();
        user.setId(id);
        user.setRole(role);
        return jwtService.generateToken(user);
    }
}
