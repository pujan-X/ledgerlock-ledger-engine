package com.ledgerlock.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

public record WithdrawalRequest(
        @NotNull(message = "accountId is required")
        UUID accountId,

        @NotNull(message = "amount is required")
        BigDecimal amount,

        @Size(max = 500, message = "description must not exceed 500 characters")
        String description,

        @Size(max = 128, message = "reference must not exceed 128 characters")
        String reference
) {
}

