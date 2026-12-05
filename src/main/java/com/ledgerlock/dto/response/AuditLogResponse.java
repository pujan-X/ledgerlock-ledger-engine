package com.ledgerlock.dto.response;

import java.time.OffsetDateTime;
import java.util.Map;

public record AuditLogResponse(
        Long id,
        String requestId,
        String actor,
        String action,
        String entity,
        String entityId,
        Map<String, Object> payload,
        OffsetDateTime createdAt
) {
}
