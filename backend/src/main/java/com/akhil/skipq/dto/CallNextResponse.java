package com.akhil.skipq.dto;

public record CallNextResponse(
        boolean called,
        String message,
        TokenResponse token
) {
    public static CallNextResponse called(TokenResponse token) {
        return new CallNextResponse(true, "Token called", token);
    }

    public static CallNextResponse empty() {
        return new CallNextResponse(false, "No waiting tokens in queue", null);
    }
}
