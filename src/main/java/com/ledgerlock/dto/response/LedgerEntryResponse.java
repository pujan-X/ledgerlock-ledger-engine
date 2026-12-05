package com.ledgerlock.dto.response;

import com.ledgerlock.domain.enums.EntryDirection;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public record LedgerEntryResponse(
        Long id,
        UUID transactionId,
        UUID accountId,
        EntryDirection direction,
        BigDecimal amount,
        BigDecimal balanceAfter,
        OffsetDateTime createdAt
) {
}

