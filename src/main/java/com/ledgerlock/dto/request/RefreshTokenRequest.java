package com.ledgerlock.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RefreshTokenRequest(
        @NotBlank(message = "Refresh token is required")
        @Size(max = 2048, message = "Refresh token must not exceed 2048 characters")
        String refreshToken
) {
}
