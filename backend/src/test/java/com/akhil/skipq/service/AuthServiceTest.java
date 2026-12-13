package com.akhil.skipq.service;

import com.akhil.skipq.dto.AuthResponse;
import com.akhil.skipq.dto.LoginRequest;
import com.akhil.skipq.dto.RegisterRequest;
import com.akhil.skipq.dto.UserResponse;
import com.akhil.skipq.entity.Role;
import com.akhil.skipq.entity.User;
import com.akhil.skipq.exception.DuplicateEmailException;
import com.akhil.skipq.exception.InvalidCredentialsException;
import com.akhil.skipq.repository.UserRepository;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    private static final String TEST_SECRET = "test-jwt-secret-key-at-least-32-bytes-long";

    @Mock
    private UserRepository userRepository;

    private PasswordEncoder passwordEncoder;
    private JwtDecoder jwtDecoder;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder();
        SecretKey key = new SecretKeySpec(TEST_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        NimbusJwtEncoder jwtEncoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        jwtDecoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        JwtService jwtService = new JwtService(jwtEncoder);
        authService = new AuthService(userRepository, passwordEncoder, jwtService);
    }

    @Test
    void registerHashesPasswordAssignsCustomerAndNormalizesEmail() {
        when(userRepository.existsByEmailIgnoreCase("alice@example.com")).thenReturn(false);
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User u = invocation.getArgument(0);
            u.setId(1L);
            return u;
        });

        UserResponse response = authService.register(new RegisterRequest("  Alice  ", " Alice@Example.com ", "secret123"));

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        User saved = captor.getValue();

        assertEquals("Alice", saved.getName());
        assertEquals("alice@example.com", saved.getEmail());
        assertEquals(Role.CUSTOMER, saved.getRole());
        assertNotEquals("secret123", saved.getPasswordHash());
        assertTrue(passwordEncoder.matches("secret123", saved.getPasswordHash()));

        assertEquals(1L, response.id());
        assertEquals("Alice", response.name());
        assertEquals("alice@example.com", response.email());
        assertEquals(Role.CUSTOMER, response.role());
    }

    @Test
    void registerRejectsDuplicateEmail() {
        when(userRepository.existsByEmailIgnoreCase("alice@example.com")).thenReturn(true);

        assertThrows(DuplicateEmailException.class,
                () -> authService.register(new RegisterRequest("Alice", "Alice@example.com", "secret123")));

        verify(userRepository, never()).save(any());
    }

    @Test
    void loginReturnsOneHourJwtWithUserIdAndRole() {
        User user = new User();
        user.setId(42L);
        user.setName("Staff Member");
        user.setEmail("staff@example.com");
        user.setPasswordHash(passwordEncoder.encode("secret123"));
        user.setRole(Role.STAFF);

        when(userRepository.findByEmailIgnoreCase("staff@example.com")).thenReturn(Optional.of(user));

        AuthResponse response = authService.login(new LoginRequest("Staff@Example.com", "secret123"));

        assertEquals("Bearer", response.tokenType());
        assertEquals(3600L, response.expiresIn());
        assertEquals(42L, response.user().id());
        assertEquals(Role.STAFF, response.user().role());

        Jwt decoded = jwtDecoder.decode(response.token());
        assertEquals("42", decoded.getSubject());
        assertEquals(42L, decoded.<Long>getClaim("userId"));
        assertEquals("STAFF", decoded.getClaimAsString("role"));
        assertEquals(3600L, Duration.between(decoded.getIssuedAt(), decoded.getExpiresAt()).getSeconds());
    }

    @Test
    void loginRejectsWrongPassword() {
        User user = new User();
        user.setId(42L);
        user.setEmail("staff@example.com");
        user.setPasswordHash(passwordEncoder.encode("secret123"));
        user.setRole(Role.STAFF);

        when(userRepository.findByEmailIgnoreCase("staff@example.com")).thenReturn(Optional.of(user));

        assertThrows(InvalidCredentialsException.class,
                () -> authService.login(new LoginRequest("staff@example.com", "wrong-pass")));
    }
}
