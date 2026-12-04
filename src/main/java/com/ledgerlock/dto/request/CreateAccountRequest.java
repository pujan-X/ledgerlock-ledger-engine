package com.ledgerlock.dto.request;

import com.ledgerlock.domain.enums.AccountType;
import com.ledgerlock.validation.ValidCurrency;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record CreateAccountRequest(
        @NotBlank(message = "Account name is required")
        @Size(min = 1, max = 120, message = "Account name must be between 1 and 120 characters")
        String name,

        @NotNull(message = "Account type is required")
        AccountType type,

        @NotBlank(message = "Currency is required")
        @ValidCurrency
        String currency,

        boolean allowOverdraft,

        UUID ownerId
) {
}
