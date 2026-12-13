package com.akhil.skipq.controller;

import com.akhil.skipq.dto.CreateTokenRequest;
import com.akhil.skipq.dto.TokenResponse;
import com.akhil.skipq.dto.UpdateTokenStatusRequest;
import com.akhil.skipq.service.TokenService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/tokens")
@RequiredArgsConstructor
public class TokenController {

    private final TokenService tokenService;

    @PostMapping
    public ResponseEntity<TokenResponse> joinQueue(
            @Valid @RequestBody CreateTokenRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long userId = extractUserId(jwt);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(tokenService.joinQueue(userId, request.serviceId()));
    }

    @GetMapping("/{id}")
    public ResponseEntity<TokenResponse> getToken(
            @PathVariable Long id,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Long userId = extractUserId(jwt);
        return ResponseEntity.ok(tokenService.getToken(id, userId));
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasRole('STAFF')")
    public ResponseEntity<TokenResponse> updateTokenStatus(
            @PathVariable Long id,
            @Valid @RequestBody UpdateTokenStatusRequest request
    ) {
        return ResponseEntity.ok(tokenService.updateTokenStatus(id, request.status()));
    }

    private Long extractUserId(Jwt jwt) {
        if (jwt.getSubject() != null && !jwt.getSubject().isBlank()) {
            return Long.valueOf(jwt.getSubject());
        }
        Object userIdClaim = jwt.getClaim("userId");
        if (userIdClaim instanceof Number number) {
            return number.longValue();
        }
        throw new IllegalStateException("JWT missing user ID");
    }
}
