package com.ledgerlock.service;

import com.ledgerlock.domain.entity.AuditLog;
import com.ledgerlock.dto.response.AuditLogResponse;
import com.ledgerlock.dto.response.PageResponse;
import com.ledgerlock.filter.RequestIdFilter;
import com.ledgerlock.repository.AuditLogRepository;
import jakarta.persistence.criteria.Predicate;
import org.slf4j.MDC;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class AuditService {

    public static final int MAX_AUDIT_PAGE_SIZE = 100;

    private final AuditLogRepository auditLogRepository;

    public AuditService(AuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    public static String currentRequestId() {
        String requestId = MDC.get(RequestIdFilter.MDC_REQUEST_ID_KEY);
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

    /**
     * Persists an audit event in its own independent transaction so events like failed logins
     * survive even when the caller throws an exception or has no active transaction.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordNewTransaction(
            String actor,
            String action,
            String entity,
            String entityId,
            Map<String, Object> payload
    ) {
        AuditLog entry = new AuditLog(currentRequestId(), actor, action, entity, entityId, payload);
        auditLogRepository.save(entry);
    }

    @Transactional(readOnly = true)
    public PageResponse<AuditLogResponse> queryAuditLogs(
            String entity,
            String entityId,
            String requestId,
            Pageable pageable
    ) {
        int cappedSize = Math.min(Math.max(1, pageable.getPageSize()), MAX_AUDIT_PAGE_SIZE);
        Pageable bounded = PageRequest.of(
                pageable.getPageNumber(),
                cappedSize,
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"))
        );

        Specification<AuditLog> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (entity != null && !entity.isBlank()) {
                predicates.add(cb.equal(root.get("entity"), entity.trim()));
            }
            if (entityId != null && !entityId.isBlank()) {
                predicates.add(cb.equal(root.get("entityId"), entityId.trim()));
            }
            if (requestId != null && !requestId.isBlank()) {
                predicates.add(cb.equal(root.get("requestId"), requestId.trim()));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Page<AuditLogResponse> page = auditLogRepository.findAll(spec, bounded)
                .map(logRow -> new AuditLogResponse(
                        logRow.getId(),
                        logRow.getRequestId(),
                        logRow.getActor(),
                        logRow.getAction(),
                        logRow.getEntity(),
                        logRow.getEntityId(),
                        logRow.getPayload(),
                        logRow.getCreatedAt()
                ));
        return PageResponse.from(page);
    }
}
