package com.akhil.skipq.controller;

import com.akhil.skipq.config.SecurityConfig;
import com.akhil.skipq.dto.CallNextResponse;
import com.akhil.skipq.dto.CreateServiceRequest;
import com.akhil.skipq.dto.ServiceQueueResponse;
import com.akhil.skipq.dto.ServiceResponse;
import com.akhil.skipq.dto.TokenResponse;
import com.akhil.skipq.dto.UpdateServiceRequest;
import com.akhil.skipq.entity.Role;
import com.akhil.skipq.entity.TokenStatus;
import com.akhil.skipq.entity.User;
import com.akhil.skipq.exception.ActiveServiceTokensException;
import com.akhil.skipq.exception.DuplicateServiceNameException;
import com.akhil.skipq.exception.GlobalExceptionHandler;
import com.akhil.skipq.exception.InvalidTokenStateException;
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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {ServiceController.class, TokenController.class})
@Import({SecurityConfig.class, GlobalExceptionHandler.class, JwtService.class})
@TestPropertySource(properties = "app.jwt.secret=test-jwt-secret-key-at-least-32-bytes-long")
class StaffControllerSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @MockitoBean
    private ServiceCounterService serviceCounterService;

    @MockitoBean
    private TokenService tokenService;

    @Test
    void callNextRequiresStaffRoleAndReturnsCalledOrEmptyResponse() throws Exception {
        mockMvc.perform(post("/api/services/1/call-next"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/services/1/call-next")
                        .header("Authorization", "Bearer " + jwtFor(10L, Role.CUSTOMER)))
                .andExpect(status().isForbidden());

        TokenResponse calledToken = new TokenResponse(
                5L, 1L, "General Consultation", 1, TokenStatus.SERVING, 0L, 0L,
                Instant.now(), Instant.now(), null
        );
        when(tokenService.callNext(1L)).thenReturn(CallNextResponse.called(calledToken));

        mockMvc.perform(post("/api/services/1/call-next")
                        .header("Authorization", "Bearer " + jwtFor(20L, Role.STAFF)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.called").value(true))
                .andExpect(jsonPath("$.token.id").value(5))
                .andExpect(jsonPath("$.token.status").value("SERVING"))
                .andExpect(jsonPath("$.token.calledAt").isNotEmpty());

        when(tokenService.callNext(2L)).thenReturn(CallNextResponse.empty());

        mockMvc.perform(post("/api/services/2/call-next")
                        .header("Authorization", "Bearer " + jwtFor(20L, Role.STAFF)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.called").value(false))
                .andExpect(jsonPath("$.message").value("No waiting tokens in queue"))
                .andExpect(jsonPath("$.token").doesNotExist());
    }

    @Test
    void callNextReturnsNotFoundForUnknownServiceAndConflictWhenAlreadyServing() throws Exception {
        when(tokenService.callNext(999L)).thenThrow(new ResourceNotFoundException("Service not found"));

        mockMvc.perform(post("/api/services/999/call-next")
                        .header("Authorization", "Bearer " + jwtFor(20L, Role.STAFF)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Service not found"));

        when(tokenService.callNext(1L))
                .thenThrow(new InvalidTokenStateException("A token is already being served for this service"));

        mockMvc.perform(post("/api/services/1/call-next")
                        .header("Authorization", "Bearer " + jwtFor(20L, Role.STAFF)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("A token is already being served for this service"));
    }

    @Test
    void updateTokenStatusRequiresStaffRoleAndValidatesTransition() throws Exception {
        mockMvc.perform(patch("/api/tokens/5")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"COMPLETED"}
                                """))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(patch("/api/tokens/5")
                        .header("Authorization", "Bearer " + jwtFor(10L, Role.CUSTOMER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"COMPLETED"}
                                """))
                .andExpect(status().isForbidden());

        TokenResponse completed = new TokenResponse(
                5L, 1L, "General Consultation", 1, TokenStatus.COMPLETED, 0L, 0L,
                Instant.now(), Instant.now(), Instant.now()
        );
        when(tokenService.updateTokenStatus(5L, TokenStatus.COMPLETED)).thenReturn(completed);

        mockMvc.perform(patch("/api/tokens/5")
                        .header("Authorization", "Bearer " + jwtFor(20L, Role.STAFF))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"COMPLETED"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.completedAt").isNotEmpty());

        when(tokenService.updateTokenStatus(5L, TokenStatus.WAITING))
                .thenThrow(new InvalidTokenStateException("Only SERVING tokens can transition to COMPLETED or SKIPPED"));

        mockMvc.perform(patch("/api/tokens/5")
                        .header("Authorization", "Bearer " + jwtFor(20L, Role.STAFF))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"WAITING"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("Only SERVING tokens can transition to COMPLETED or SKIPPED"));

        mockMvc.perform(patch("/api/tokens/5")
                        .header("Authorization", "Bearer " + jwtFor(20L, Role.STAFF))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.status").exists());
    }

    @Test
    void getServiceQueueRequiresStaffRoleAndReturnsQueueSnapshot() throws Exception {
        mockMvc.perform(get("/api/services/1/queue"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/services/1/queue")
                        .header("Authorization", "Bearer " + jwtFor(10L, Role.CUSTOMER)))
                .andExpect(status().isForbidden());

        TokenResponse serving = new TokenResponse(
                5L, 1L, "General Consultation", 1, TokenStatus.SERVING, 0L, 0L,
                Instant.now(), Instant.now(), null
        );
        when(tokenService.getServiceQueue(1L)).thenReturn(
                new ServiceQueueResponse(1L, "General Consultation", List.of(serving), 3L)
        );

        mockMvc.perform(get("/api/services/1/queue")
                        .header("Authorization", "Bearer " + jwtFor(20L, Role.STAFF)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.serviceId").value(1))
                .andExpect(jsonPath("$.waitingCount").value(3))
                .andExpect(jsonPath("$.servingTokens[0].tokenNumber").value(1))
                .andExpect(jsonPath("$.servingTokens[0].status").value("SERVING"));

        when(tokenService.getServiceQueue(999L)).thenThrow(new ResourceNotFoundException("Service not found"));

        mockMvc.perform(get("/api/services/999/queue")
                        .header("Authorization", "Bearer " + jwtFor(20L, Role.STAFF)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Service not found"));
    }

    @Test
    void createServiceRequiresStaffRoleValidatesRangeAndRejectsDuplicates() throws Exception {
        mockMvc.perform(post("/api/services")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Pharmacy","avgMinutes":10}
                                """))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/services")
                        .header("Authorization", "Bearer " + jwtFor(10L, Role.CUSTOMER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Pharmacy","avgMinutes":10}
                                """))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/services")
                        .header("Authorization", "Bearer " + jwtFor(20L, Role.STAFF))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"","avgMinutes":241}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.name").exists())
                .andExpect(jsonPath("$.fields.avgMinutes").exists());

        when(serviceCounterService.createService(any(CreateServiceRequest.class)))
                .thenReturn(new ServiceResponse(3L, "Pharmacy", 10));

        mockMvc.perform(post("/api/services")
                        .header("Authorization", "Bearer " + jwtFor(20L, Role.STAFF))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Pharmacy","avgMinutes":10}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(3))
                .andExpect(jsonPath("$.name").value("Pharmacy"))
                .andExpect(jsonPath("$.avgMinutes").value(10));

        when(serviceCounterService.createService(any(CreateServiceRequest.class)))
                .thenThrow(new DuplicateServiceNameException("A service with this name already exists"));

        mockMvc.perform(post("/api/services")
                        .header("Authorization", "Bearer " + jwtFor(20L, Role.STAFF))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"pharmacy","avgMinutes":10}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("A service with this name already exists"));
    }

    @Test
    void updateServiceRequiresStaffRoleValidatesAndReturnsOkOrErrors() throws Exception {
        mockMvc.perform(put("/api/services/3")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Express","avgMinutes":8}
                                """))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(put("/api/services/3")
                        .header("Authorization", "Bearer " + jwtFor(10L, Role.CUSTOMER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Express","avgMinutes":8}
                                """))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/services/3")
                        .header("Authorization", "Bearer " + jwtFor(20L, Role.STAFF))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"","avgMinutes":0}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.name").exists())
                .andExpect(jsonPath("$.fields.avgMinutes").exists());

        when(serviceCounterService.updateService(eq(3L), any(UpdateServiceRequest.class)))
                .thenReturn(new ServiceResponse(3L, "Express", 8));

        mockMvc.perform(put("/api/services/3")
                        .header("Authorization", "Bearer " + jwtFor(20L, Role.STAFF))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Express","avgMinutes":8}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Express"))
                .andExpect(jsonPath("$.avgMinutes").value(8));

        when(serviceCounterService.updateService(eq(3L), any(UpdateServiceRequest.class)))
                .thenThrow(new DuplicateServiceNameException("A service with this name already exists"));

        mockMvc.perform(put("/api/services/3")
                        .header("Authorization", "Bearer " + jwtFor(20L, Role.STAFF))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Billing","avgMinutes":8}
                                """))
                .andExpect(status().isConflict());
    }

    @Test
    void deleteServiceRequiresStaffRoleAndMapsConflictOrNotFound() throws Exception {
        mockMvc.perform(delete("/api/services/3"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(delete("/api/services/3")
                        .header("Authorization", "Bearer " + jwtFor(10L, Role.CUSTOMER)))
                .andExpect(status().isForbidden());

        doNothing().when(serviceCounterService).deleteService(3L);

        mockMvc.perform(delete("/api/services/3")
                        .header("Authorization", "Bearer " + jwtFor(20L, Role.STAFF)))
                .andExpect(status().isNoContent());

        doThrow(new ActiveServiceTokensException("Cannot delete a service with WAITING or SERVING tokens"))
                .when(serviceCounterService).deleteService(4L);

        mockMvc.perform(delete("/api/services/4")
                        .header("Authorization", "Bearer " + jwtFor(20L, Role.STAFF)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("Cannot delete a service with WAITING or SERVING tokens"));

        doThrow(new ResourceNotFoundException("Service not found"))
                .when(serviceCounterService).deleteService(999L);

        mockMvc.perform(delete("/api/services/999")
                        .header("Authorization", "Bearer " + jwtFor(20L, Role.STAFF)))
                .andExpect(status().isNotFound());
    }

    private String jwtFor(Long id, Role role) {
        User user = new User();
        user.setId(id);
        user.setRole(role);
        return jwtService.generateToken(user);
    }
}
