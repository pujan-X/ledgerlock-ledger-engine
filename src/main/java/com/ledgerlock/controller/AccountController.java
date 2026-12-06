package com.ledgerlock.controller;

import com.ledgerlock.dto.request.CreateAccountRequest;
import com.ledgerlock.dto.response.AccountResponse;
import com.ledgerlock.dto.response.BalanceResponse;
import com.ledgerlock.dto.response.LedgerEntryResponse;
import com.ledgerlock.dto.response.PageResponse;
import com.ledgerlock.security.LedgerUserPrincipal;
import com.ledgerlock.service.AccountService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/accounts")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Accounts", description = "Account creation, ownership-scoped listing, ledger statement entries, and balances")
public class AccountController {

    private static final String PROBLEM_JSON = "application/problem+json";

    private final AccountService accountService;

    public AccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    @PostMapping
    @Operation(
            summary = "Create a new ledger account",
            description = "CUSTOMER callers may create CUSTOMER_WALLET accounts for themselves only; ASSET, LIABILITY, EQUITY, REVENUE, and EXPENSE types require ADMIN."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Account created"),
            @ApiResponse(responseCode = "400", description = "VALIDATION_ERROR, INVALID_CURRENCY", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "401", description = "UNAUTHORIZED", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "403", description = "FORBIDDEN (non-wallet type or creating for another user)", content = @Content(mediaType = PROBLEM_JSON))
    })
    public ResponseEntity<AccountResponse> createAccount(
            @Valid @RequestBody CreateAccountRequest request,
            @AuthenticationPrincipal LedgerUserPrincipal principal
    ) {
        AccountResponse created = accountService.createAccount(request, principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get account details by ID")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Account found"),
            @ApiResponse(responseCode = "400", description = "INVALID_PARAMETER", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "401", description = "UNAUTHORIZED", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "403", description = "FORBIDDEN", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "404", description = "ACCOUNT_NOT_FOUND", content = @Content(mediaType = PROBLEM_JSON))
    })
    public ResponseEntity<AccountResponse> getAccount(
            @PathVariable UUID id,
            @AuthenticationPrincipal LedgerUserPrincipal principal
    ) {
        return ResponseEntity.ok(accountService.getAccount(id, principal));
    }

    @GetMapping
    @Operation(summary = "List accounts (owned accounts for CUSTOMER; all accounts for ADMIN; max page size 100)")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Paginated account list"),
            @ApiResponse(responseCode = "400", description = "INVALID_REQUEST (disallowed sort field)", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "401", description = "UNAUTHORIZED", content = @Content(mediaType = PROBLEM_JSON))
    })
    public ResponseEntity<PageResponse<AccountResponse>> listAccounts(
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable,
            @AuthenticationPrincipal LedgerUserPrincipal principal
    ) {
        return ResponseEntity.ok(accountService.listAccounts(pageable, principal));
    }

    @GetMapping("/{id}/entries")
    @Operation(summary = "Get paginated ledger entries statement for an account (newest first)")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Paginated statement entries"),
            @ApiResponse(responseCode = "400", description = "INVALID_PARAMETER, INVALID_REQUEST", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "401", description = "UNAUTHORIZED", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "403", description = "FORBIDDEN", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "404", description = "ACCOUNT_NOT_FOUND", content = @Content(mediaType = PROBLEM_JSON))
    })
    public ResponseEntity<PageResponse<LedgerEntryResponse>> getAccountEntries(
            @PathVariable UUID id,
            @PageableDefault(size = 20) Pageable pageable,
            @AuthenticationPrincipal LedgerUserPrincipal principal
    ) {
        return ResponseEntity.ok(accountService.getAccountEntries(id, pageable, principal));
    }

    @GetMapping("/{id}/balance")
    @Operation(summary = "Get account balance (cached by default, or ?mode=computed from ledger_entries)")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Balance resolved"),
            @ApiResponse(responseCode = "400", description = "INVALID_REQUEST (unsupported mode) or INVALID_PARAMETER", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "401", description = "UNAUTHORIZED", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "403", description = "FORBIDDEN", content = @Content(mediaType = PROBLEM_JSON)),
            @ApiResponse(responseCode = "404", description = "ACCOUNT_NOT_FOUND", content = @Content(mediaType = PROBLEM_JSON))
    })
    public ResponseEntity<BalanceResponse> getAccountBalance(
            @PathVariable UUID id,
            @Parameter(description = "Balance source: 'cached' (default) or 'computed' from sum(CREDIT)-sum(DEBIT)", example = "cached")
            @RequestParam(defaultValue = "cached") String mode,
            @AuthenticationPrincipal LedgerUserPrincipal principal
    ) {
        return ResponseEntity.ok(accountService.getAccountBalance(id, mode, principal));
    }
}
