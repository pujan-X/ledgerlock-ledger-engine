package com.ledgerlock.dto.response;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public record BalanceResponse(
        UUID accountId,
        String currency,
        BigDecimal balance,
        String mode,
        OffsetDateTime asOf
) {
}

