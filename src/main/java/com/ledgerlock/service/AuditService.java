package com.ledgerlock.service;

import com.ledgerlock.domain.entity.AuditLog;
import com.ledgerlock.repository.AuditLogRepository;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

@Service
public class AuditService {

    private final AuditLogRepository auditLogRepository;

    public AuditService(AuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    public static String currentRequestId() {
        String requestId = MDC.get("requestId");
        return (requestId == null || requestId.isBlank()) ? UUID.randomUUID().toString() : requestId;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(String actor, String action, String entity, String entityId, Map<String, Object> payload) {
        record(currentRequestId(), actor, action, entity, entityId, payload);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(
            String requestId,
            String actor,
            String action,
            String entity,
            String entityId,
            Map<String, Object> payload
    ) {
        AuditLog entry = new AuditLog(requestId, actor, action, entity, entityId, payload);
        auditLogRepository.save(entry);
    }
}
