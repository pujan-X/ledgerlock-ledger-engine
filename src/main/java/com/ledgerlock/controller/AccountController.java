package com.ledgerlock.controller;

import com.ledgerlock.dto.request.CreateAccountRequest;
import com.ledgerlock.dto.response.AccountResponse;
import com.ledgerlock.dto.response.BalanceResponse;
import com.ledgerlock.dto.response.LedgerEntryResponse;
import com.ledgerlock.dto.response.PageResponse;
import com.ledgerlock.security.LedgerUserPrincipal;
import com.ledgerlock.service.AccountService;
import io.swagger.v3.oas.annotations.Operation;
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
@Tag(name = "Accounts", description = "Account creation and retrieval endpoints")
public class AccountController {

    private final AccountService accountService;

    public AccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    @PostMapping
    @Operation(summary = "Create a new ledger account")
    public ResponseEntity<AccountResponse> createAccount(
            @Valid @RequestBody CreateAccountRequest request,
            @AuthenticationPrincipal LedgerUserPrincipal principal
    ) {
        AccountResponse created = accountService.createAccount(request, principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get account details by ID")
    public ResponseEntity<AccountResponse> getAccount(
            @PathVariable UUID id,
            @AuthenticationPrincipal LedgerUserPrincipal principal
    ) {
        return ResponseEntity.ok(accountService.getAccount(id, principal));
    }

    @GetMapping
    @Operation(summary = "List accounts (scoped to owned accounts for CUSTOMER, all accounts for ADMIN)")
    public ResponseEntity<PageResponse<AccountResponse>> listAccounts(
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable,
            @AuthenticationPrincipal LedgerUserPrincipal principal
    ) {
        return ResponseEntity.ok(accountService.listAccounts(pageable, principal));
    }

    @GetMapping("/{id}/entries")
    @Operation(summary = "Get paginated ledger entries statement for an account (newest first)")
    public ResponseEntity<PageResponse<LedgerEntryResponse>> getAccountEntries(
            @PathVariable UUID id,
            @PageableDefault(size = 20) Pageable pageable,
            @AuthenticationPrincipal LedgerUserPrincipal principal
    ) {
        return ResponseEntity.ok(accountService.getAccountEntries(id, pageable, principal));
    }

    @GetMapping("/{id}/balance")
    @Operation(summary = "Get account balance (cached by default, or ?mode=computed from ledger_entries)")
    public ResponseEntity<BalanceResponse> getAccountBalance(
            @PathVariable UUID id,
            @RequestParam(defaultValue = "cached") String mode,
            @AuthenticationPrincipal LedgerUserPrincipal principal
    ) {
        return ResponseEntity.ok(accountService.getAccountBalance(id, mode, principal));
    }
}
