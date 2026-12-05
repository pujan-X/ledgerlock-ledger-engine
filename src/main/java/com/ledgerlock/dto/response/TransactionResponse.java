package com.ledgerlock.dto.response;

import com.ledgerlock.domain.enums.TransactionStatus;
import com.ledgerlock.domain.enums.TransactionType;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record TransactionResponse(
        UUID id,
        String idempotencyKey,
        TransactionType type,
        TransactionStatus status,
        String description,
        String reference,
        UUID reversalOf,
        String requestId,
        OffsetDateTime createdAt,
        List<LedgerEntryResponse> entries
) {
}

