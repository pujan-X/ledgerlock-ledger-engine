package com.ledgerlock.dto.request;

import com.ledgerlock.domain.enums.AccountType;
import com.ledgerlock.validation.ValidCurrency;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record CreateAccountRequest(
        @Schema(description = "Human-readable account label", example = "Alice USD Checking")
        @NotBlank(message = "Account name is required")
        @Size(min = 1, max = 120, message = "Account name must be between 1 and 120 characters")
        String name,

        @Schema(description = "Account classification (CUSTOMER callers are restricted to CUSTOMER_WALLET)", example = "CUSTOMER_WALLET")
        @NotNull(message = "Account type is required")
        AccountType type,

        @Schema(description = "ISO-4217 uppercase 3-letter currency code", example = "USD")
        @NotBlank(message = "Currency is required")
        @ValidCurrency
        String currency,

        @Schema(description = "Whether negative balance is permitted (non-CUSTOMER_WALLET admin accounts only)", example = "false")
        boolean allowOverdraft,

        @Schema(description = "Optional target owner UUID (ADMIN only; ignored/rejected if different for CUSTOMER)")
        UUID ownerId
) {
}
