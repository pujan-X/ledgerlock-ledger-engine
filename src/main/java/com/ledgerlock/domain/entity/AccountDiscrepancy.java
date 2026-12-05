package com.ledgerlock.domain.entity;

import java.math.BigDecimal;
import java.util.UUID;

public record AccountDiscrepancy(
        UUID accountId,
        String accountName,
        String currency,
        BigDecimal cachedBalance,
        BigDecimal computedBalance,
        BigDecimal latestEntryBalanceAfter,
        BigDecimal difference,
        String reason
) {
}
