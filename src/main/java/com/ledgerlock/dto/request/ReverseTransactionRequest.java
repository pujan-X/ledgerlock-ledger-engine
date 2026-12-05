package com.ledgerlock.dto.request;

import jakarta.validation.constraints.Size;

public record ReverseTransactionRequest(
        @Size(max = 500, message = "reason must not exceed 500 characters")
        String reason
) {
}
