package com.ledgerlock.controller;

import com.ledgerlock.dto.response.AuditLogResponse;
import com.ledgerlock.dto.response.PageResponse;
import com.ledgerlock.dto.response.ReconciliationReportResponse;
import com.ledgerlock.security.LedgerUserPrincipal;
import com.ledgerlock.service.AuditService;
import com.ledgerlock.service.ReconciliationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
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
@Tag(name = "Admin [ADMIN ONLY]", description = "Privileged reconciliation and immutable audit-trail endpoints (ADMIN role required)")
public class AdminController {

    private static final String PROBLEM_JSON = "application/problem+json";

    private final ReconciliationService reconciliationService;
    private final AuditService auditService;

    public AdminController(ReconciliationService reconciliationService, AuditService auditService) {
        this.reconciliationService = reconciliationService;
        this.auditService = auditService;
    }

    @PostMapping("/reconciliation/run")
    @Operation(
            summary = "[ADMIN ONLY] Trigger a non-blocking snapshot reconciliation run",
            description = "Runs inside a READ ONLY + REPEATABLE READ transaction so MVCC snapshot verification never locks accounts."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Reconciliation report persisted and returned"),
            @ApiResponse(responseCode = "401", description = "UNAUTHORIZED", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "403", description = "Non-admin caller rejected (FORBIDDEN)", content = @Content(mediaType = PROBLEM_JSON))
    })
    public ResponseEntity<ReconciliationReportResponse> runReconciliation(
            @AuthenticationPrincipal LedgerUserPrincipal principal
    ) {
        return ResponseEntity.ok(reconciliationService.runReconciliation(principal.getEmail()));
    }

    @GetMapping("/reconciliation/report")
    @Operation(summary = "[ADMIN ONLY] Get the latest reconciliation report")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Latest report returned"),
            @ApiResponse(responseCode = "401", description = "UNAUTHORIZED", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "403", description = "FORBIDDEN", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "404", description = "No reports generated yet (RESOURCE_NOT_FOUND)", content = @Content(mediaType = PROBLEM_JSON))
    })
    public ResponseEntity<ReconciliationReportResponse> getLatestReport() {
        return ResponseEntity.ok(reconciliationService.getLatestReport());
    }

    @GetMapping("/reconciliation/reports")
    @Operation(summary = "[ADMIN ONLY] Get paginated reconciliation history")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Paginated reports returned"),
            @ApiResponse(responseCode = "400", description = "INVALID_REQUEST (disallowed sort field)", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "401", description = "UNAUTHORIZED", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "403", description = "FORBIDDEN", content = @Content(mediaType = PROBLEM_JSON))
    })
    public ResponseEntity<PageResponse<ReconciliationReportResponse>> listReports(
            @PageableDefault(size = 20) Pageable pageable
    ) {
        return ResponseEntity.ok(reconciliationReportRepositoryPage(pageable));
    }

    @GetMapping("/audit")
    @Operation(summary = "[ADMIN ONLY] Query append-only audit log entries (max page size 100)")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Paginated audit events returned"),
            @ApiResponse(responseCode = "400", description = "INVALID_REQUEST (disallowed sort field)", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "401", description = "UNAUTHORIZED", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "403", description = "FORBIDDEN", content = @Content(mediaType = PROBLEM_JSON))
    })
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
