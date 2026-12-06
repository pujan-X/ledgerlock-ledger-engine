package com.ledgerlock.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

public record WithdrawalRequest(
        @Schema(description = "Source wallet account UUID", example = "11111111-1111-1111-1111-111111111111")
        @NotNull(message = "accountId is required")
        UUID accountId,

        @Schema(description = "Positive monetary amount with up to 4 decimal places", example = "50.0000")
        @NotNull(message = "amount is required")
        BigDecimal amount,

        @Schema(description = "Optional human-readable memo", example = "ATM / wire payout")
        @Size(max = 500, message = "description must not exceed 500 characters")
        String description,

        @Schema(description = "Optional external correlation reference", example = "WIRE-10492")
        @Size(max = 128, message = "reference must not exceed 128 characters")
        String reference
) {
}
