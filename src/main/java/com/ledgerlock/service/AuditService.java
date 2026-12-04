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

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(String actor, String action, String entity, String entityId, Map<String, Object> payload) {
        String requestId = MDC.get("requestId");
        if (requestId == null || requestId.isBlank()) {
            requestId = UUID.randomUUID().toString();
        }
        AuditLog entry = new AuditLog(requestId, actor, action, entity, entityId, payload);
        auditLogRepository.save(entry);
    }
}
