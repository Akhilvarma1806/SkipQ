package com.akhil.skipq.controller;

import com.akhil.skipq.config.SecurityConfig;
import com.akhil.skipq.dto.AuthResponse;
import com.akhil.skipq.dto.LoginRequest;
import com.akhil.skipq.dto.RegisterRequest;
import com.akhil.skipq.dto.UserResponse;
import com.akhil.skipq.entity.Role;
import com.akhil.skipq.entity.User;
import com.akhil.skipq.exception.DuplicateEmailException;
import com.akhil.skipq.exception.GlobalExceptionHandler;
import com.akhil.skipq.exception.InvalidCredentialsException;
import com.akhil.skipq.service.AuthService;
import com.akhil.skipq.service.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {AuthController.class, AuthControllerSecurityTest.DummySecuredController.class})
@Import({SecurityConfig.class, GlobalExceptionHandler.class, JwtService.class, AuthControllerSecurityTest.DummySecuredController.class})
@TestPropertySource(properties = "app.jwt.secret=test-jwt-secret-key-at-least-32-bytes-long")
class AuthControllerSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @MockitoBean
    private AuthService authService;

    @RestController
    static class DummySecuredController {
        @GetMapping("/api/staff/ping")
        String staffPing() {
            return "staff-ok";
        }

        @GetMapping("/api/protected/ping")
        String protectedPing() {
            return "auth-ok";
        }
    }

    @Test
    void registerIsPublicReturnsCreatedAndNeverExposesPasswordHash() throws Exception {
        when(authService.register(any(RegisterRequest.class)))
                .thenReturn(new UserResponse(1L, "Alice", "alice@example.com", Role.CUSTOMER));

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Alice","email":"alice@example.com","password":"secret123"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.email").value("alice@example.com"))
                .andExpect(jsonPath("$.role").value("CUSTOMER"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
    }

    @Test
    void registerRejectsInvalidInput() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"","email":"not-an-email","password":"123"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.name").exists())
                .andExpect(jsonPath("$.fields.email").exists())
                .andExpect(jsonPath("$.fields.password").exists());
    }

    @Test
    void registerReturnsConflictOnDuplicateEmail() throws Exception {
        when(authService.register(any(RegisterRequest.class)))
                .thenThrow(new DuplicateEmailException("Email is already registered"));

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Alice","email":"alice@example.com","password":"secret123"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("Email is already registered"));
    }

    @Test
    void loginIsPublicAndReturnsToken() throws Exception {
        UserResponse user = new UserResponse(1L, "Alice", "alice@example.com", Role.CUSTOMER);
        when(authService.login(any(LoginRequest.class)))
                .thenReturn(new AuthResponse("jwt-token", "Bearer", 3600L, user));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"alice@example.com","password":"secret123"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").value("jwt-token"))
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(3600))
                .andExpect(jsonPath("$.user.passwordHash").doesNotExist());
    }

    @Test
    void loginReturnsUnauthorizedOnInvalidCredentials() throws Exception {
        when(authService.login(any(LoginRequest.class)))
                .thenThrow(new InvalidCredentialsException("Invalid email or password"));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"alice@example.com","password":"wrong"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Invalid email or password"));
    }

    @Test
    void protectedEndpointRequiresAuthenticationAndIsStateless() throws Exception {
        mockMvc.perform(get("/api/protected/ping"))
                .andExpect(status().isUnauthorized());

        String customerJwt = tokenFor(10L, Role.CUSTOMER);
        MvcResult result = mockMvc.perform(get("/api/protected/ping")
                        .header("Authorization", "Bearer " + customerJwt))
                .andExpect(status().isOk())
                .andReturn();

        assertNull(result.getRequest().getSession(false));
    }

    @Test
    void staffEndpointRequiresStaffRole() throws Exception {
        String customerJwt = tokenFor(10L, Role.CUSTOMER);
        mockMvc.perform(get("/api/staff/ping")
                        .header("Authorization", "Bearer " + customerJwt))
                .andExpect(status().isForbidden());

        String staffJwt = tokenFor(20L, Role.STAFF);
        mockMvc.perform(get("/api/staff/ping")
                        .header("Authorization", "Bearer " + staffJwt))
                .andExpect(status().isOk());
    }

    private String tokenFor(Long id, Role role) {
        User user = new User();
        user.setId(id);
        user.setRole(role);
        return jwtService.generateToken(user);
    }
}
