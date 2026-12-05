package com.ledgerlock.controller;

import com.ledgerlock.dto.request.DepositRequest;
import com.ledgerlock.dto.request.ReverseTransactionRequest;
import com.ledgerlock.dto.request.TransferRequest;
import com.ledgerlock.dto.request.WithdrawalRequest;
import com.ledgerlock.dto.response.TransactionResponse;
import com.ledgerlock.metrics.LedgerMetrics;
import com.ledgerlock.security.LedgerUserPrincipal;
import com.ledgerlock.service.IdempotencyService;
import com.ledgerlock.service.IdempotentResult;
import com.ledgerlock.service.LedgerService;
import com.ledgerlock.service.RequestFingerprint;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Ledger", description = "Double-entry money movements, reversals, and transaction inspection")
public class LedgerController {

    private static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
    private static final String IDEMPOTENT_REPLAYED_HEADER = "Idempotent-Replayed";

    private final LedgerService ledgerService;
    private final IdempotencyService idempotencyService;
    private final LedgerMetrics ledgerMetrics;

    public LedgerController(
            LedgerService ledgerService,
            IdempotencyService idempotencyService,
            LedgerMetrics ledgerMetrics
    ) {
        this.ledgerService = ledgerService;
        this.idempotencyService = idempotencyService;
        this.ledgerMetrics = ledgerMetrics;
    }

    @PostMapping("/transfers")
    @Operation(summary = "Transfer funds atomically between two accounts")
    public ResponseEntity<TransactionResponse> transfer(
            @RequestHeader(IDEMPOTENCY_KEY_HEADER) String idempotencyKey,
            @Valid @RequestBody TransferRequest request,
            @AuthenticationPrincipal LedgerUserPrincipal principal
    ) {
        String hash = RequestFingerprint.forTransfer(request);
        IdempotentResult<TransactionResponse> result = idempotencyService.execute(
                principal.getUserId(),
                idempotencyKey,
                hash,
                () -> ledgerService.transfer(request, idempotencyKey, hash, principal)
        );
        if (!result.replayed()) {
            ledgerMetrics.incrementTransfers();
        }
        return toResponseEntity(result);
    }

    @PostMapping("/deposits")
    @Operation(summary = "Deposit external funds into an account")
    public ResponseEntity<TransactionResponse> deposit(
            @RequestHeader(IDEMPOTENCY_KEY_HEADER) String idempotencyKey,
            @Valid @RequestBody DepositRequest request,
            @AuthenticationPrincipal LedgerUserPrincipal principal
    ) {
        String hash = RequestFingerprint.forDeposit(request);
        IdempotentResult<TransactionResponse> result = idempotencyService.execute(
                principal.getUserId(),
                idempotencyKey,
                hash,
                () -> ledgerService.deposit(request, idempotencyKey, hash, principal)
        );
        return toResponseEntity(result);
    }

    @PostMapping("/withdrawals")
    @Operation(summary = "Withdraw funds from an account")
    public ResponseEntity<TransactionResponse> withdrawal(
            @RequestHeader(IDEMPOTENCY_KEY_HEADER) String idempotencyKey,
            @Valid @RequestBody WithdrawalRequest request,
            @AuthenticationPrincipal LedgerUserPrincipal principal
    ) {
        String hash = RequestFingerprint.forWithdrawal(request);
        IdempotentResult<TransactionResponse> result = idempotencyService.execute(
                principal.getUserId(),
                idempotencyKey,
                hash,
                () -> ledgerService.withdrawal(request, idempotencyKey, hash, principal)
        );
        return toResponseEntity(result);
    }

    @PostMapping("/transactions/{id}/reverse")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Create a compensating reversal transaction (ADMIN only)")
    public ResponseEntity<TransactionResponse> reverseTransaction(
            @PathVariable UUID id,
            @RequestHeader(IDEMPOTENCY_KEY_HEADER) String idempotencyKey,
            @Valid @RequestBody(required = false) ReverseTransactionRequest request,
            @AuthenticationPrincipal LedgerUserPrincipal principal
    ) {
        String hash = RequestFingerprint.forReversal(id, request);
        IdempotentResult<TransactionResponse> result = idempotencyService.execute(
                principal.getUserId(),
                idempotencyKey,
                hash,
                () -> ledgerService.reverseTransaction(id, request, idempotencyKey, hash, principal)
        );
        return toResponseEntity(result);
    }

    @GetMapping("/transactions/{id}")
    @Operation(summary = "Fetch a transaction and its double-entry ledger entries")
    public ResponseEntity<TransactionResponse> getTransaction(
            @PathVariable UUID id,
            @AuthenticationPrincipal LedgerUserPrincipal principal
    ) {
        return ResponseEntity.ok(ledgerService.getTransaction(id, principal));
    }

    private ResponseEntity<TransactionResponse> toResponseEntity(IdempotentResult<TransactionResponse> result) {
        if (result.replayed()) {
            return ResponseEntity.ok()
                    .header(IDEMPOTENT_REPLAYED_HEADER, "true")
                    .body(result.body());
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(result.body());
    }
}
