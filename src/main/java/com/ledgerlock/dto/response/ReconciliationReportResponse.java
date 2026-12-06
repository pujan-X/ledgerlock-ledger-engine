package com.ledgerlock.dto.response;

import com.ledgerlock.domain.entity.AccountDiscrepancy;
import com.ledgerlock.domain.enums.ReconciliationStatus;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record ReconciliationReportResponse(
        UUID id,
        ReconciliationStatus status,
        int accountsChecked,
        int mismatchedAccounts,
        int totalDiscrepancyCount,
        int unbalancedTransactions,
        BigDecimal totalDebits,
        BigDecimal totalCredits,
        boolean globalBalanced,
        Map<String, BigDecimal> currencyTotals,
        List<AccountDiscrepancy> discrepancies,
        String triggeredBy,
        String requestId,
        OffsetDateTime createdAt
) {
}
