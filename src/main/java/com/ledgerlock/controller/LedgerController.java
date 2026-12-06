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
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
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
@Tag(name = "Ledger", description = "Double-entry money movements, ADMIN-only compensating reversals, and transaction lookup")
public class LedgerController {

    private static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
    private static final String IDEMPOTENT_REPLAYED_HEADER = "Idempotent-Replayed";
    private static final String PROBLEM_JSON = "application/problem+json";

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
    @Operation(
            summary = "Transfer funds atomically between two active same-currency accounts",
            description = "Locks accounts in canonical UUID order using SELECT ... FOR UPDATE before debiting source and crediting destination."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Transfer posted"),
            @ApiResponse(responseCode = "200", description = "Idempotent replay of committed transfer",
                    headers = @Header(name = IDEMPOTENT_REPLAYED_HEADER, description = "Always 'true' when replayed", schema = @Schema(type = "string"))),
            @ApiResponse(responseCode = "400", description = "Validation, amount precision, or key format error (VALIDATION_ERROR, INVALID_AMOUNT, INVALID_IDEMPOTENCY_KEY, MISSING_HEADER)", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "401", description = "Missing or invalid JWT (UNAUTHORIZED)", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "403", description = "Caller does not own source account or targeted settlement account (FORBIDDEN)", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "404", description = "Account not found (ACCOUNT_NOT_FOUND)", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "409", description = "Duplicate key still in progress (IDEMPOTENCY_IN_PROGRESS + Retry-After)", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "422", description = "Business rule error: INSUFFICIENT_FUNDS, CURRENCY_MISMATCH, ACCOUNT_NOT_ACTIVE, IDEMPOTENCY_KEY_REUSED",
                    content = @Content(mediaType = PROBLEM_JSON, examples = @ExampleObject(value = """
                            {"type":"https://ledgerlock.dev/problems/insufficient-funds","title":"Insufficient Funds","status":422,"detail":"Insufficient funds in account ...","code":"INSUFFICIENT_FUNDS","requestId":"7b2f8d4e-..."}"""))),
            @ApiResponse(responseCode = "429", description = "Per-user money-movement or IP rate limit exceeded (RATE_LIMITED)", content = @Content(mediaType = PROBLEM_JSON))
    })
    public ResponseEntity<TransactionResponse> transfer(
            @Parameter(in = ParameterIn.HEADER, name = IDEMPOTENCY_KEY_HEADER, required = true,
                    description = "Caller-scoped idempotency key matching ^[A-Za-z0-9_-]{3,64}$",
                    example = "tr-20261206-0001")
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
    @Operation(
            summary = "Deposit external funds into an owned wallet",
            description = "Debits the per-currency system settlement account and credits the target wallet."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Deposit posted"),
            @ApiResponse(responseCode = "200", description = "Idempotent replay of committed deposit",
                    headers = @Header(name = IDEMPOTENT_REPLAYED_HEADER, description = "Always 'true' when replayed", schema = @Schema(type = "string"))),
            @ApiResponse(responseCode = "400", description = "VALIDATION_ERROR, INVALID_AMOUNT, INVALID_IDEMPOTENCY_KEY, MISSING_HEADER", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "401", description = "UNAUTHORIZED", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "403", description = "FORBIDDEN", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "404", description = "ACCOUNT_NOT_FOUND", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "409", description = "IDEMPOTENCY_IN_PROGRESS", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "422", description = "ACCOUNT_NOT_ACTIVE, IDEMPOTENCY_KEY_REUSED", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "429", description = "RATE_LIMITED", content = @Content(mediaType = PROBLEM_JSON))
    })
    public ResponseEntity<TransactionResponse> deposit(
            @Parameter(in = ParameterIn.HEADER, name = IDEMPOTENCY_KEY_HEADER, required = true,
                    description = "Caller-scoped idempotency key matching ^[A-Za-z0-9_-]{3,64}$",
                    example = "dep-20261206-0001")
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
    @Operation(
            summary = "Withdraw funds from an owned wallet",
            description = "Debits the source account and credits the per-currency system settlement account."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Withdrawal posted"),
            @ApiResponse(responseCode = "200", description = "Idempotent replay of committed withdrawal",
                    headers = @Header(name = IDEMPOTENT_REPLAYED_HEADER, description = "Always 'true' when replayed", schema = @Schema(type = "string"))),
            @ApiResponse(responseCode = "400", description = "VALIDATION_ERROR, INVALID_AMOUNT, INVALID_IDEMPOTENCY_KEY, MISSING_HEADER", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "401", description = "UNAUTHORIZED", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "403", description = "FORBIDDEN", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "404", description = "ACCOUNT_NOT_FOUND", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "409", description = "IDEMPOTENCY_IN_PROGRESS", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "422", description = "INSUFFICIENT_FUNDS, ACCOUNT_NOT_ACTIVE, IDEMPOTENCY_KEY_REUSED", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "429", description = "RATE_LIMITED", content = @Content(mediaType = PROBLEM_JSON))
    })
    public ResponseEntity<TransactionResponse> withdrawal(
            @Parameter(in = ParameterIn.HEADER, name = IDEMPOTENCY_KEY_HEADER, required = true,
                    description = "Caller-scoped idempotency key matching ^[A-Za-z0-9_-]{3,64}$",
                    example = "wd-20261206-0001")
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
    @Operation(
            summary = "[ADMIN ONLY] Create a compensating reversal transaction",
            description = "Locks the original transaction row and affected accounts in ascending order, posts swapped ledger legs, and marks the original REVERSED without mutating historical entries."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Reversal transaction posted"),
            @ApiResponse(responseCode = "200", description = "Idempotent replay of reversal",
                    headers = @Header(name = IDEMPOTENT_REPLAYED_HEADER, description = "Always 'true' when replayed", schema = @Schema(type = "string"))),
            @ApiResponse(responseCode = "400", description = "INVALID_PARAMETER, VALIDATION_ERROR, INVALID_IDEMPOTENCY_KEY, MISSING_HEADER", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "401", description = "UNAUTHORIZED", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "403", description = "Customer role rejected (FORBIDDEN)", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "404", description = "RESOURCE_NOT_FOUND", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "409", description = "TRANSACTION_ALREADY_REVERSED, REVERSAL_NOT_ALLOWED, REVERSAL_BALANCE_VIOLATION, IDEMPOTENCY_IN_PROGRESS",
                    content = @Content(mediaType = PROBLEM_JSON, examples = @ExampleObject(value = """
                            {"type":"https://ledgerlock.dev/problems/reversal-balance-violation","title":"Reversal Balance Violation","status":409,"detail":"Cannot reverse transaction ...","code":"REVERSAL_BALANCE_VIOLATION","requestId":"7b2f8d4e-..."}"""))),
            @ApiResponse(responseCode = "422", description = "IDEMPOTENCY_KEY_REUSED", content = @Content(mediaType = PROBLEM_JSON))
    })
    public ResponseEntity<TransactionResponse> reverseTransaction(
            @Parameter(description = "Original POSTED transaction UUID") @PathVariable UUID id,
            @Parameter(in = ParameterIn.HEADER, name = IDEMPOTENCY_KEY_HEADER, required = true,
                    description = "Caller-scoped idempotency key matching ^[A-Za-z0-9_-]{3,64}$",
                    example = "rev-20261206-0001")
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
    @Operation(summary = "Fetch a transaction and its immutable double-entry ledger entries")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Transaction found"),
            @ApiResponse(responseCode = "400", description = "INVALID_PARAMETER", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "401", description = "UNAUTHORIZED", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "403", description = "FORBIDDEN", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "404", description = "RESOURCE_NOT_FOUND", content = @Content(mediaType = PROBLEM_JSON))
    })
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
