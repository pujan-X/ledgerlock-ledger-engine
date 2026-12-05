package com.ledgerlock.controller;

import com.ledgerlock.dto.response.AuditLogResponse;
import com.ledgerlock.dto.response.PageResponse;
import com.ledgerlock.dto.response.ReconciliationReportResponse;
import com.ledgerlock.security.LedgerUserPrincipal;
import com.ledgerlock.service.AuditService;
import com.ledgerlock.service.ReconciliationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('ADMIN')")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Admin", description = "Reconciliation and audit trail endpoints (ADMIN only)")
public class AdminController {

    private final ReconciliationService reconciliationService;
    private final AuditService auditService;

    public AdminController(ReconciliationService reconciliationService, AuditService auditService) {
        this.reconciliationService = reconciliationService;
        this.auditService = auditService;
    }

    @PostMapping("/reconciliation/run")
    @Operation(summary = "Trigger an on-demand ledger reconciliation run")
    public ResponseEntity<ReconciliationReportResponse> runReconciliation(
            @AuthenticationPrincipal LedgerUserPrincipal principal
    ) {
        return ResponseEntity.ok(reconciliationService.runReconciliation(principal.getEmail()));
    }

    @GetMapping("/reconciliation/report")
    @Operation(summary = "Get the latest reconciliation report")
    public ResponseEntity<ReconciliationReportResponse> getLatestReport() {
        return ResponseEntity.ok(reconciliationService.getLatestReport());
    }

    @GetMapping("/reconciliation/reports")
    @Operation(summary = "Get paginated reconciliation history")
    public ResponseEntity<PageResponse<ReconciliationReportResponse>> listReports(
            @PageableDefault(size = 20) Pageable pageable
    ) {
        return ResponseEntity.ok(reconciliationReportRepositoryPage(pageable));
    }

    @GetMapping("/audit")
    @Operation(summary = "Query append-only audit log entries (max page size 100)")
    public ResponseEntity<PageResponse<AuditLogResponse>> queryAuditLog(
            @RequestParam(required = false) String entity,
            @RequestParam(required = false) String entityId,
            @RequestParam(required = false) String requestId,
            @PageableDefault(size = 20) Pageable pageable
    ) {
        return ResponseEntity.ok(auditService.queryAuditLogs(entity, entityId, requestId, pageable));
    }

    private PageResponse<ReconciliationReportResponse> reconciliationReportRepositoryPage(Pageable pageable) {
        return reconciliationService.listReports(pageable);
    }
}
