package com.ledgerlock.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

public record DepositRequest(
        @Schema(description = "Target wallet account UUID", example = "11111111-1111-1111-1111-111111111111")
        @NotNull(message = "accountId is required")
        UUID accountId,

        @Schema(description = "Positive monetary amount with up to 4 decimal places", example = "250.0000")
        @NotNull(message = "amount is required")
        BigDecimal amount,

        @Schema(description = "Optional human-readable memo", example = "ACH funding deposit")
        @Size(max = 500, message = "description must not exceed 500 characters")
        String description,

        @Schema(description = "Optional external correlation reference", example = "ACH-90421")
        @Size(max = 128, message = "reference must not exceed 128 characters")
        String reference
) {
}
