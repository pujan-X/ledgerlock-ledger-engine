package com.ledgerlock.dto.response;

import com.ledgerlock.domain.enums.AccountStatus;
import com.ledgerlock.domain.enums.AccountType;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public record AccountResponse(
        UUID id,
        UUID ownerId,
        String name,
        AccountType type,
        String currency,
        BigDecimal balance,
        boolean allowOverdraft,
        AccountStatus status,
        OffsetDateTime createdAt
) {
}
