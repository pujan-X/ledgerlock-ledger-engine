package com.ledgerlock.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

public record TransferRequest(
        @Schema(description = "Source account UUID (DEBIT leg)", example = "11111111-1111-1111-1111-111111111111")
        @NotNull(message = "fromAccountId is required")
        UUID fromAccountId,

        @Schema(description = "Destination account UUID (CREDIT leg)", example = "22222222-2222-2222-2222-222222222222")
        @NotNull(message = "toAccountId is required")
        UUID toAccountId,

        @Schema(description = "Positive transfer amount with up to 4 decimal places", example = "75.2500")
        @NotNull(message = "amount is required")
        BigDecimal amount,

        @Schema(description = "Optional transfer description", example = "Invoice #4821 settlement")
        @Size(max = 500, message = "description must not exceed 500 characters")
        String description,

        @Schema(description = "Optional external reference", example = "INV-4821")
        @Size(max = 128, message = "reference must not exceed 128 characters")
        String reference
) {
}
