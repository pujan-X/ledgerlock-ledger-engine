package com.ledgerlock.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RefreshTokenRequest(
        @Schema(description = "Opaque/JWT refresh token returned by /login or /refresh", example = "eyJhbGciOiJIUzI1NiJ9...")
        @NotBlank(message = "Refresh token is required")
        @Size(max = 2048, message = "Refresh token must not exceed 2048 characters")
        String refreshToken
) {
}
