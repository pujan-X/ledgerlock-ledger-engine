package com.ledgerlock.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

public record ReverseTransactionRequest(
        @Schema(description = "Optional audit justification for reversing the transaction", example = "Duplicate merchant settlement requested by ops")
        @Size(max = 500, message = "reason must not exceed 500 characters")
        String reason
) {
}
