package com.ledgerlock.config;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.context.annotation.Configuration;

@Configuration
@OpenAPIDefinition(
        info = @Info(
                title = "LedgerLock API",
                version = "v1",
                description = """
                        Double-entry financial ledger engine backed by PostgreSQL 16 (pessimistic lock ordering, \
                        deferred double-entry constraint triggers, append-only ledger/audit tables) and Redis 7.

                        ### Sign Convention
                        Every account balance equals `SUM(CREDIT) - SUM(DEBIT)`.
                        - **Deposit**: `DEBIT` system settlement account (`ASSET`, overdraft allowed), `CREDIT` target account.
                        - **Withdrawal**: `DEBIT` source account, `CREDIT` system settlement account.
                        - **Transfer**: `DEBIT` source account, `CREDIT` destination account.
                        - **Reversal**: compensating `REVERSAL` transaction with swapped legs.

                        ### Idempotency (`Idempotency-Key` Header)
                        All money movements (`POST /transfers`, `POST /deposits`, `POST /withdrawals`, \
                        `POST /transactions/{id}/reverse`) require `Idempotency-Key` matching `^[A-Za-z0-9_-]{3,64}$`, scoped per caller:
                        - New request committed: `201 Created`
                        - Same key + identical canonical payload: `200 OK` with `Idempotent-Replayed: true`
                        - Concurrent duplicate still running: `409 Conflict` (`IDEMPOTENCY_IN_PROGRESS`) with `Retry-After`
                        - Same key reused with different payload: `422 Unprocessable Entity` (`IDEMPOTENCY_KEY_REUSED`)

                        ### RFC 7807 Problem Details Error Codes
                        All error responses use `application/problem+json` including `code`, `requestId`, and `timestamp`:
                        - `400`: `VALIDATION_ERROR`, `INVALID_AMOUNT`, `INVALID_CURRENCY`, `INVALID_IDEMPOTENCY_KEY`, `WEAK_PASSWORD`, `INVALID_PARAMETER`, `INVALID_REQUEST`, `MISSING_HEADER`, `MISSING_REQUEST_PARAMETER`, `MALFORMED_JSON`
                        - `401`: `UNAUTHORIZED`
                        - `403`: `FORBIDDEN`
                        - `404`: `ACCOUNT_NOT_FOUND`, `RESOURCE_NOT_FOUND`
                        - `409`: `IDEMPOTENCY_IN_PROGRESS`, `TRANSACTION_ALREADY_REVERSED`, `REVERSAL_NOT_ALLOWED`, `REVERSAL_BALANCE_VIOLATION`, `DUPLICATE_RESOURCE`, `OPTIMISTIC_LOCK_CONFLICT`, `DATA_INTEGRITY_VIOLATION`
                        - `413`: `PAYLOAD_TOO_LARGE`
                        - `415`: `UNSUPPORTED_MEDIA_TYPE`
                        - `422`: `INSUFFICIENT_FUNDS`, `CURRENCY_MISMATCH`, `ACCOUNT_NOT_ACTIVE`, `IDEMPOTENCY_KEY_REUSED`
                        - `429`: `RATE_LIMITED` (with `Retry-After`)
                        - `500`: `INTERNAL_ERROR`"""
        ),
        tags = {
                @Tag(name = "Auth", description = "Public customer registration, authentication, refresh-token rotation, and logout"),
                @Tag(name = "Accounts", description = "Wallet/ledger account management, paginated statement entries, and balances"),
                @Tag(name = "Ledger", description = "Idempotent double-entry deposits, withdrawals, transfers, reversals [ADMIN], and lookup"),
                @Tag(name = "Admin [ADMIN ONLY]", description = "Privileged reconciliation execution/reports and immutable audit log queries (ADMIN role required)")
        }
)
@SecurityScheme(
        name = "bearerAuth",
        type = SecuritySchemeType.HTTP,
        scheme = "bearer",
        bearerFormat = "JWT"
)
public class OpenApiConfig {
}
