package com.akhil.skipq.controller;

import com.akhil.skipq.config.SecurityConfig;
import com.akhil.skipq.dto.CallNextResponse;
import com.akhil.skipq.dto.ServiceQueueResponse;
import com.akhil.skipq.dto.TokenResponse;
import com.akhil.skipq.entity.Role;
import com.akhil.skipq.entity.TokenStatus;
import com.akhil.skipq.entity.User;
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

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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

    private String jwtFor(Long id, Role role) {
        User user = new User();
        user.setId(id);
        user.setRole(role);
        return jwtService.generateToken(user);
    }
}
