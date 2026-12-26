# LedgerLock Architecture

Purpose: Explains the tech stack, system boundaries, package layout, database schema, transfer flow, and security design.
Last updated: 2026-12-26

## Tech Stack

Versions below come directly from `pom.xml` and `frontend/package.json`.

### Backend (`pom.xml`)

| Component | Technology | Version |
|---|---|---|
| Language | Java (Eclipse Temurin) | `21` |
| Framework | Spring Boot (`spring-boot-starter-parent`) | `3.5.16` |
| Database driver | PostgreSQL JDBC (`org.postgresql:postgresql`) | `42.7.12` |
| Servlet container | Apache Tomcat (`tomcat.version`) | `10.1.63` |
| Redis client base | Netty (`netty.version`) | `4.1.142.Final` |
| JSON | Jackson BOM (`jackson-bom.version`) | `2.21.10` |
| Migrations | Flyway (`flyway-core`, `flyway-database-postgresql`) | Managed by Spring Boot `3.5.16` |
| JWT | JJWT (`io.jsonwebtoken:jjwt-*`) | `0.12.6` |
| Rate limiting | Bucket4j (`bucket4j_jdk17-core`, `bucket4j_jdk17-lettuce`) | `8.14.0` |
| API docs | springdoc-openapi (`springdoc-openapi-starter-webmvc-ui`) | `2.8.6` |
| Logging | Logstash Logback Encoder | `8.0` |
| Integration tests | Testcontainers BOM | `1.21.4` |
| Coverage gate | JaCoCo Maven Plugin | `0.8.12` (`>= 80%` line coverage) |

### Frontend (`frontend/package.json`)

| Component | Technology | Version |
|---|---|---|
| UI library | React / React DOM | `^18.3.1` |
| Build tool | Vite | `5.4.21` (in `frontend/package-lock.json`) |
| Language | TypeScript | `^5.7.2` |
| Routing | React Router (`react-router`) | `^7.18.8` |
| Server state | TanStack Query (`@tanstack/react-query`) | `^5.62.7` |
| Forms & validation | React Hook Form / Zod / `@hookform/resolvers` | `^7.54.2` / `^3.24.1` / `^3.10.0` |
| Styling | Tailwind CSS | `^3.4.17` |
| Animation & icons | Framer Motion / Lucide React | `^11.15.0` / `^0.468.0` |
| Fonts | `@fontsource/source-serif-4`, `inter`, `jetbrains-mono` | `^5.3.2`, `^5.3.2`, `^5.1.1` |
| Testing | Vitest / React Testing Library / Playwright | `^2.1.8` / `^16.1.0` / `^1.66.0` |

### Infrastructure & CI

- **Runtime image:** Multi-stage `Dockerfile` (`maven:3.9-eclipse-temurin-21-alpine` build stage, `eclipse-temurin:21-jre-alpine` non-root runtime stage with daily `APK_CACHE_BUST`).
- **CI:** `.github/workflows/ci.yml` runs unit tests, `mvn -B verify` (Testcontainers + JaCoCo), Docker build, Trivy `fs` and `image` scans (`CRITICAL,HIGH`), and frontend `npm ci`, `format:check`, `lint`, `test`, `build`.
- **Hosting:** React frontend on Vercel, Spring Boot API + PostgreSQL 16 + Valkey/Redis on Render.

## System Diagram

```mermaid
flowchart LR
    Browser["React App (Vercel)\nledgerlock-two.vercel.app"] -->|HTTPS JSON + JWT| API["Spring Boot API (Render)\nledgerlock-ledger-engine.onrender.com"]
    API -->|JDBC + HikariCP| PG[("PostgreSQL 16\nSource of truth\nFlyway V1-V6 + Triggers")]
    API -->|Lettuce| Redis[("Redis / Valkey\nIdempotency, Rate Limits,\nRefresh Sessions, Cron Lock")]
    Scheduler["ReconciliationScheduler\nCron + Redis Lock"] --> API
```

## Backend Package Structure

All Java source lives under `src/main/java/com/ledgerlock/`:

| Package | Responsibility |
|---|---|
| `LedgerLockApplication` | Spring Boot entry point. |
| `config` | Security, CORS, JWT properties, Jackson hardening, OpenAPI, prod startup checks (`ProdSecurityValidator`), admin & settlement bootstrap (`AdminBootstrapInitializer`). |
| `controller` | REST endpoints: `AuthController`, `AccountController`, `LedgerController`, `AdminController`. |
| `domain/entity` | JPA entities: `User`, `Role`, `Account`, `Transaction`, `LedgerEntry`, `AuditLog`, `ReconciliationReport`, `AccountDiscrepancy`. |
| `domain/enums` | `UserRole`, `AccountType`, `AccountStatus`, `TransactionType`, `TransactionStatus`, `EntryDirection`, `ReconciliationStatus`. |
| `dto/request` & `dto/response` | Validated request payloads and response records (`PageResponse`, `TransactionResponse`, etc.). |
| `exception` | Domain exceptions and `GlobalExceptionHandler` (RFC 7807 `application/problem+json` with `code` and `requestId`). |
| `filter` | Servlet filters: `RequestIdFilter`, `RequestSizeLimitFilter` (64 KB), `RateLimitFilter`. |
| `mapper` | Entity-to-DTO mappers (`AccountMapper`, `TransactionMapper`, `UserMapper`). |
| `metrics` | Micrometer counters and gauges (`LedgerMetrics`). |
| `repository` | Spring Data JPA repositories with `ORDER BY id ASC ... FOR UPDATE` locking queries. |
| `security` | `JwtTokenProvider`, `JwtAuthenticationFilter`, `RefreshTokenService`, `RateLimiterService`, `LedgerUserDetailsService`, `LedgerUserPrincipal`, RFC 7807 entry point / denied handlers. |
| `service` | `AuthService`, `AccountService`, `LedgerService`, `SettlementAccountService`, `IdempotencyService`, `RequestFingerprint`, `ReconciliationService`, `ReconciliationScheduler`, `AuditService`. |
| `util` | `LogMasker` (masks emails and IDs in logs) and `PaginationUtils` (caps page size at `100`, allow-lists sort fields). |
| `validation` | `ValidCurrency` / `IsoCurrencyValidator` (ISO 4217) and `PasswordPolicyValidator`. |

## Database Schema Overview (Flyway V1–V6)

| Migration | Summary |
|---|---|
| `V1__init_schema.sql` | Creates `roles` (seeded `ADMIN`, `CUSTOMER`), `users`, `user_roles`, `accounts`, `transactions`, `ledger_entries`, `audit_log`, `reconciliation_reports`, and indexes. |
| `V2__immutability_and_double_entry_triggers.sql` | Adds append-only triggers on `ledger_entries` and `audit_log`, plus deferred double-entry trigger on `ledger_entries`. |
| `V3__settlement_account_uniqueness.sql` | Adds partial unique index `uq_accounts_system_settlement_currency` on `accounts (currency) WHERE name LIKE 'SYSTEM_SETTLEMENT_%'`. |
| `V4__scoped_idempotency.sql` | Adds `transactions.initiated_by` and replaces global unique key with `UNIQUE (initiated_by, idempotency_key)`. |
| `V5__reconciliation_status_and_details.sql` | Changes `reconciliation_reports.status` to `OK` / `DRIFT_DETECTED` and adds `unbalanced_transactions` and `currency_totals` JSONB. |
| `V6__security_hardening_and_reconciliation_count.sql` | Adds `reconciliation_reports.total_discrepancy_count` and `users.failed_login_attempts` / `users.locked_until`. |

### Key Database Constraints & Triggers

- **Append-only triggers (`V2`):** `trg_ledger_entries_immutable` and `trg_audit_log_immutable` (`BEFORE UPDATE OR DELETE`) call `prevent_append_only_mutation()` and raise `restrict_violation`.
- **Deferred balance-check constraint trigger (`V2`):** `trg_verify_transaction_balanced` (`AFTER INSERT ON ledger_entries DEFERRABLE INITIALLY DEFERRED`) checks at commit time that every transaction has `>= 2` entries and `SUM(DEBIT) == SUM(CREDIT)`.
- **Overdraft check (`V1`):** `chk_accounts_no_negative_balance` enforces `allow_overdraft = TRUE OR cached_balance >= 0`.
- **Positive entry amount (`V1`):** `chk_ledger_entries_amount_positive` enforces `amount > 0` on `NUMERIC(19, 4)`.
- **Scoped idempotency (`V4`):** `uq_transactions_initiated_by_idempotency_key` enforces `UNIQUE (initiated_by, idempotency_key)`.
- **Single reversal per transaction (`V1`):** partial unique index `uq_transactions_reversal_of` on `transactions (reversal_of) WHERE reversal_of IS NOT NULL`.
- **One settlement account per currency (`V3`):** partial unique index `uq_accounts_system_settlement_currency`.

## Transfer Flow (Sequence Diagram)

```mermaid
sequenceDiagram
    autonumber
    participant Client
    participant Filter as Auth & Security Filters
    participant Idem as IdempotencyService
    participant Redis as Redis / Valkey
    participant Ledger as LedgerService
    participant DB as PostgreSQL 16

    Client->>Filter: POST /api/v1/transfers (Bearer JWT, Idempotency-Key)
    Filter->>Filter: RequestIdFilter -> SizeLimit (64KB) -> JwtAuth -> RateLimit
    Filter->>Idem: Authenticated request + SHA-256 fingerprint

    Idem->>Redis: SET idem:userId:key "IN_PROGRESS|hash" NX EX 60
    alt Key exists in Redis
        Idem->>DB: Check committed tx if IN_PROGRESS or load txId if COMPLETED
        Idem-->>Client: 200 Replay (same hash) / 422 (hash mismatch) / 409 (still running)
    else Key acquired (or Redis unavailable -> fall through to DB)
        Idem->>Ledger: Execute transfer inside @Transactional
        Ledger->>Ledger: Sort [fromAccountId, toAccountId] by UUID::toString
        Ledger->>DB: SELECT ... FROM accounts WHERE id IN (...) ORDER BY id ASC FOR UPDATE
        DB-->>Ledger: Locked Account rows
        Ledger->>Ledger: Validate ACTIVE, same currency, amount > 0, sufficient balance
        Ledger->>DB: INSERT transaction + 2 ledger_entries (DEBIT/CREDIT)
        Ledger->>DB: UPDATE accounts.cached_balance + INSERT audit_log
        DB->>DB: COMMIT (deferred trigger checks SUM(DEBIT) == SUM(CREDIT))
        DB-->>Ledger: Committed TransactionResponse
        Ledger-->>Idem: Result
        Idem->>Redis: SET idem:userId:key "COMPLETED|hash|txId" EX 86400
        Idem-->>Client: 201 Created (TransactionResponse)
    end
```

## Key Design Decisions

- **Canonical lock ordering:** UUIDs are sorted with `UUID::toString` (matching PostgreSQL unsigned UUID order, not Java's signed `UUID.compareTo`) and locked in one `ORDER BY id ASC ... FOR UPDATE` query. This removes circular waits between opposing transfers.
- **Pessimistic locking over optimistic locking:** Hot accounts would cause retry storms under optimistic locking. `PESSIMISTIC_WRITE` serializes access cleanly while keeping `@Version` on `Account` as an extra guard.
- **Dual-layer idempotency:** Redis `SET NX` absorbs bursts (`IN_PROGRESS` TTL `60s`, `COMPLETED` TTL configured by `IDEMPOTENCY_TTL_HOURS`, default `24h`). PostgreSQL is checked before returning `409` and enforces `UNIQUE (initiated_by, idempotency_key)` if Redis is down.
- **Cached + computed balances:** `accounts.cached_balance` gives O(1) reads, updated in the same locked transaction as `ledger_entries`. Reconciliation and `?mode=computed` recompute `SUM(CREDIT) - SUM(DEBIT)` from raw entries.
- **Compensating reversals instead of deletes:** Mistakes are fixed by posting a new `REVERSAL` transaction with opposite entries and marking the original `REVERSED`. Historical `ledger_entries` rows never change.
- **Read-only `REPEATABLE READ` reconciliation:** Uses PostgreSQL MVCC snapshots without taking row locks, so it never blocks transfers. It reports `DRIFT_DETECTED` and never auto-fixes balances. Stored discrepancies are capped at `1,000`, with `total_discrepancy_count` recording the full count.
- **Per-currency settlement accounts:** Deposits debit `SYSTEM_SETTLEMENT_{CCY}` and withdrawals credit it (`allow_overdraft = true`). Pre-created at startup for `SETTLEMENT_BOOTSTRAP_CURRENCIES` (`USD,EUR,INR,GBP`), with race-safe `ON CONFLICT DO NOTHING` lazy fallback in the caller's transaction (`REQUIRED`, not `REQUIRES_NEW`).
- **Connection pool sizing:** Each in-flight write holds a HikariCP connection while waiting on row locks, so `DB_POOL_MAX_SIZE` caps concurrent writes (default `20`, tests `8`, concurrency suite `32`, load test `40`).

## Security Design

- **Authentication:** Stateless JWTs signed with HMAC-SHA256 (`JWT_SECRET`, min 256-bit, no default in committed config). Access tokens expire in `15` minutes (`JWT_ACCESS_EXPIRATION_MS=900000`).
- **Refresh token rotation & reuse detection:** `RefreshTokenService` stores the active token `jti` per session family in Redis (`rt:family:{familyId}`, with bounded in-memory fallback if Redis is down). Every refresh rotates the token; presenting an old token revokes the entire session family and writes a `SESSION_REVOKED_REUSE` audit row. Logout revokes the family.
- **Passwords & enumeration defense:** BCrypt hashing, minimum 12 chars, common-password list check, and email-substring rejection. Unknown emails run a dummy BCrypt check and return the same `401` body as wrong passwords. Registration always returns `202` with a generic message.
- **Rate limiting & lockout:** Bucket4j (`bucket4j_jdk17-lettuce` with local fallback when Redis fails): login `5/min` per IP and per email, money movement `30/min` per user, general API `120/min` per IP. `5` failed logins lock the account for `15` minutes (`users.locked_until`).
- **HTTP hardening & proxy IP:** `RequestSizeLimitFilter` caps bodies at `64 KB`; Jackson caps nesting depth; security headers include HSTS, `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, CSP, and `Cache-Control: no-store`. `server.forward-headers-strategy=native` resolves client IPs only from trusted proxy CIDRs (`TRUSTED_PROXY_REGEX`).
- **Log safety:** `LogMasker` masks emails (`a***@domain.com`) and IDs in logs. Passwords, tokens, and `Authorization` headers are never logged.
