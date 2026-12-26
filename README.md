# LedgerLock

[![LedgerLock CI](https://github.com/pujan-X/ledgerlock-ledger-engine/actions/workflows/ci.yml/badge.svg)](https://github.com/pujan-X/ledgerlock-ledger-engine/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![Java 21](https://img.shields.io/badge/Java-21-orange.svg)](#tech-stack)

A double-entry financial ledger engine engineered for strict correctness under concurrency, client retries, and database failures.

## Live Demo

| | Link |
|---|---|
| **Web app** | https://ledgerlock-two.vercel.app |
| **API health check** | https://ledgerlock-ledger-engine.onrender.com/actuator/health |
| **Source code** | https://github.com/pujan-X/ledgerlock-ledger-engine |

> **Demo only. Fake money.** Please use a throwaway email and password, and do not enter real personal or financial data.
>
> **Cold start:** the backend runs on a free hosting tier that sleeps when idle. The first request can take up to a minute while it wakes up. The app shows a "waking up the server" message during that time.

**Try this in 2 minutes:**
1. Register two demo users (use a private window for the second one).
2. Create a wallet, then **Add test money**.
3. **Send money** to the second user's wallet ID.
4. Click **Retry demo** on the receipt to see the same request replayed without charging twice.
5. Open the **Statement** and the transaction detail to see the two balanced double-entry lines.

Feedback is welcome through the Feedback tab in the app.

## Why LedgerLock Exists

Most backend bugs in payment and wallet systems are silent data-corruption bugs that never show up in sequential integration tests:

- **Lost updates (read-modify-write race):** Two concurrent withdrawals both read $100.00, both see sufficient funds, and both write back $50.00, creating $50.00 out of thin air.
- **Cyclic deadlocks:** Transfer A -> B locks account A then requests B, while concurrent transfer B -> A locks B and requests A. Under real load, database deadlock victims fail transactions and cause retry storms.
- **Retry double-spends:** Mobile and webhook clients time out on slow responses and retry the same `POST /transfers` payload, debiting a user twice unless idempotency is scoped, fingerprinted, and backed by an authoritative unique constraint.
- **Silent history corruption and float drift:** Storing mutable balance columns without an immutable journal, using binary floating-point math, or patching broken rows directly makes audits impossible and lets rounding errors accumulate.

**How LedgerLock solves all four:**

- Every money movement records an immutable transaction and two balanced double-entry legs (`DEBIT` and `CREDIT`), where every account balance equals `SUM(CREDIT) - SUM(DEBIT)`.
- Multi-account operations sort involved UUIDs canonically (`UUID::toString`) to match PostgreSQL `ORDER BY id ASC ... FOR UPDATE`, eliminating circular lock waits by construction, and balances are validated only after row locks are held.
- Per-caller idempotency combines a Redis `SET NX` fast path (60s in-progress TTL, 24h completion TTL) with an authoritative PostgreSQL `UNIQUE (initiated_by, idempotency_key)` constraint, so Redis outages never cause duplicate charges or dropped requests.
- PostgreSQL `BEFORE UPDATE OR DELETE` triggers enforce append-only immutability on `ledger_entries` and `audit_log`, a `DEFERRABLE INITIALLY DEFERRED` constraint trigger rejects unbalanced transactions on commit, and a `CHECK` constraint blocks negative balances on non-overdraft accounts even if Java validation is bypassed.

## Architecture Diagrams

### 1. System Architecture

```mermaid
flowchart TD
    Client["API Client / JMeter / Browser"] --> Proxy["Reverse Proxy / Load Balancer\n(X-Forwarded-For / X-Forwarded-Proto)"]
    Proxy --> Filters["Servlet & Security Filters\nRequestIdFilter -> SizeLimit (64KB) -> JwtAuth -> RateLimitFilter"]
    Filters --> Controllers["REST Controllers\nAuth | Accounts | Ledger | Admin"]

    Controllers --> Idem["IdempotencyService\nSHA-256 Fingerprint + Redis SET NX"]
    Controllers --> AcctSvc["AccountService & AuthService\nBCrypt + Refresh Rotation + Lockout"]
    Idem --> Ledger["LedgerService\nSorted Pessimistic Locks + Double-Entry"]
    Ledger --> Settle["SettlementAccountService\nPer-Currency ASSET Overdraft Accounts"]
    Controllers --> AdminSvc["ReconciliationService & AuditService\nREAD ONLY + REPEATABLE READ Snapshot"]
    Scheduler["ReconciliationScheduler\nCron + Redis Distributed Lock"] --> AdminSvc

    Ledger --> PG[("PostgreSQL 16\nFlyway V1-V6, Triggers, CHECK, FOR UPDATE")]
    AcctSvc --> PG
    AdminSvc --> PG

    Idem --> Redis[("Redis 7\nIdempotency, Rate Limits, Refresh Families, Locks")]
    Filters --> Redis
    AcctSvc --> Redis
    Scheduler --> Redis

    Controllers --> Obs["Actuator & Micrometer Metrics\n/actuator/health, info, metrics"]
```

### 2. Data Model (ER Diagram)

```mermaid
erDiagram
    ROLES {
        smallserial id PK
        varchar name UK "ADMIN | CUSTOMER"
    }
    USERS {
        uuid id PK
        varchar email UK
        varchar full_name
        varchar password_hash
        boolean enabled
        int failed_login_attempts
        timestamptz locked_until
        timestamptz created_at
    }
    USER_ROLES {
        uuid user_id PK,FK
        smallint role_id PK,FK
    }
    ACCOUNTS {
        uuid id PK
        uuid owner_id FK
        varchar name
        varchar type "CUSTOMER_WALLET | ASSET | ..."
        varchar currency "ISO-4217"
        numeric cached_balance "NUMERIC(19,4)"
        boolean allow_overdraft
        varchar status "ACTIVE | FROZEN | CLOSED"
        bigint version
        timestamptz created_at
    }
    TRANSACTIONS {
        uuid id PK
        uuid initiated_by FK
        varchar idempotency_key "UK(initiated_by, idempotency_key)"
        varchar request_hash
        varchar type "TRANSFER | DEPOSIT | WITHDRAWAL | REVERSAL"
        varchar status "POSTED | FAILED | REVERSED"
        uuid reversal_of FK
        varchar request_id
        timestamptz created_at
    }
    LEDGER_ENTRIES {
        bigserial id PK
        uuid transaction_id FK
        uuid account_id FK
        varchar direction "DEBIT | CREDIT"
        numeric amount "NUMERIC(19,4) > 0"
        numeric balance_after "NUMERIC(19,4)"
        timestamptz created_at
    }
    AUDIT_LOG {
        bigserial id PK
        varchar request_id
        varchar actor
        varchar action
        varchar entity
        varchar entity_id
        jsonb payload
        timestamptz created_at
    }
    RECONCILIATION_REPORTS {
        uuid id PK
        varchar status "OK | DRIFT_DETECTED"
        int accounts_checked
        int mismatched_accounts
        int total_discrepancy_count
        int unbalanced_transactions
        numeric total_debits
        numeric total_credits
        boolean global_balanced
        jsonb currency_totals
        jsonb discrepancies "Capped at 1000 rows"
        varchar triggered_by
        varchar request_id
        timestamptz created_at
    }

    ROLES ||--o{ USER_ROLES : grants
    USERS ||--o{ USER_ROLES : has
    USERS ||--o{ ACCOUNTS : owns
    USERS ||--o{ TRANSACTIONS : initiates
    TRANSACTIONS ||--o{ LEDGER_ENTRIES : contains
    TRANSACTIONS ||--o| TRANSACTIONS : reversed_by
    ACCOUNTS ||--o{ LEDGER_ENTRIES : records
```

### 3. Sequence Diagram: Idempotent Transfer & Replay

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant I as IdempotencyService
    participant R as Redis 7
    participant L as LedgerService
    participant DB as PostgreSQL 16

    C->>I: POST /api/v1/transfers (Idempotency-Key: K)
    I->>R: SET idem:userId:K = "IN_PROGRESS|hash" NX EX 60
    R-->>I: OK (lock acquired)

    I->>L: transfer(request, K, hash)
    L->>L: Sort [fromId, toId] by UUID::toString
    L->>DB: SELECT ... FROM accounts WHERE id IN (...) ORDER BY id ASC FOR UPDATE
    DB-->>L: Locked Account rows (latest committed balances)
    L->>L: Validate ACTIVE, same currency, sufficient funds, amount > 0
    L->>DB: INSERT transactions, INSERT 2 ledger_entries (DEBIT/CREDIT), UPDATE accounts, INSERT audit_log
    DB->>DB: COMMIT -> DEFERRABLE trg_verify_transaction_balanced checks SUM(DEBIT)==SUM(CREDIT)
    DB-->>L: Committed TransactionResponse
    L-->>I: Created response

    I->>R: SET idem:userId:K = "COMPLETED|hash|txId" EX 86400
    I-->>C: 201 Created (TransactionResponse)

    Note over C,DB: Client retries network request with same Idempotency-Key K and identical payload
    C->>I: POST /api/v1/transfers (Idempotency-Key: K)
    I->>R: GET idem:userId:K
    R-->>I: "COMPLETED|hash|txId"
    I->>DB: Load committed Transaction + LedgerEntries (txId)
    DB-->>I: TransactionResponse
    I-->>C: 200 OK (Idempotent-Replayed: true, identical TransactionResponse)
```

---

## Features & Tech Stack

### Features

- **Double-entry accounting:** credit-positive ledger (`SUM(CREDIT) - SUM(DEBIT)`), `NUMERIC(19, 4)` fixed-point scale (up to 999,999,999,999,999.9999), pre-created `SYSTEM_SETTLEMENT_{CCY}` accounts (USD, EUR, INR, GBP) plus race-safe lazy creation via `ON CONFLICT DO NOTHING`.
- **Deadlock-free pessimistic locking:** canonical ascending UUID lock acquisition in a single `ORDER BY id ASC ... FOR UPDATE` query.
- **Dual-layer scoped idempotency:** caller-scoped `Idempotency-Key` with SHA-256 canonical request fingerprinting, `422 IDEMPOTENCY_KEY_REUSED` payload-mismatch detection, `409 IDEMPOTENCY_IN_PROGRESS` (`Retry-After`), `200` with `Idempotent-Replayed: true` on replay, and automatic PostgreSQL fallback during Redis outages.
- **Compensating reversals:** admin-only atomic reversals creating mirrored `REVERSAL` entries and marking the original transaction `REVERSED` without editing historical rows.
- **Snapshot reconciliation and audit trail:** `READ ONLY` + `REPEATABLE READ` verification of cached vs computed balances, latest `balance_after`, per-transaction balance, global debit/credit equality, and per-currency zero-sum conservation. An append-only `audit_log` is populated with the MDC `requestId`.
- **Security hardening:** stateless JWT authentication (15 min access tokens), refresh-token family rotation with reuse detection, BCrypt password hashing, 5-failure 15-minute account lockout, Bucket4j rate limiting (Redis with local fallback), strict security headers, JSON nesting and size bounds, and masked PII in logs.
- **Web interface:** React + TypeScript app with wallets, test deposits, a confirm-then-send flow, an idempotent "Retry demo", ledger-style statements, a double-entry transaction view, and an admin Integrity Check and Audit Log.

### Tech Stack

| Layer | Technology |
|---|---|
| Language & runtime | Java 21 (Eclipse Temurin) |
| Framework | Spring Boot 3.5.16 (Web, Validation, Security, Data JPA, Data Redis, Actuator) |
| Database & migrations | PostgreSQL 16 + Flyway (V1 to V6) |
| Cache / coordination | Redis 7 (Valkey on Render) + Lettuce |
| Rate limiting | Bucket4j 8.14.0 |
| Auth & tokens | Spring Security + JJWT 0.12.6 (HMAC-SHA256) |
| API docs & logging | springdoc-openapi 2.8.6 (Swagger UI) + Logstash Logback JSON encoder |
| Testing & coverage | JUnit 5, MockMvc, Testcontainers, Surefire, Failsafe, JaCoCo (80% line-coverage gate) |
| Frontend | React, TypeScript, Vite, Tailwind CSS, TanStack Query, Vitest, Playwright |
| Load & security tooling | Apache JMeter 5.6.3, Docker multi-stage layered build, GitHub Actions, Trivy, Dependabot |
| Hosting | Render (backend, PostgreSQL, Redis-compatible Key Value), Vercel (frontend) |

## API Overview

Interactive Swagger docs are available at `/swagger-ui/index.html` (OpenAPI spec at `/v3/api-docs`) in local and non-prod profiles, or when `SWAGGER_ENABLED=true`. Swagger is disabled in the hosted production deployment. All errors return RFC 7807 `application/problem+json` with stable `code`, `requestId`, and `timestamp` fields.

| Method | Path | Required role | Idempotency-Key header |
|---|---|---|---|
| POST | `/api/v1/auth/register` | Public | No (returns a generic 202) |
| POST | `/api/v1/auth/login` | Public | No |
| POST | `/api/v1/auth/refresh` | Public | No (rotating refresh token) |
| POST | `/api/v1/auth/logout` | Authenticated | No (revokes the session family) |
| POST | `/api/v1/accounts` | CUSTOMER (wallets only) / ADMIN | No |
| GET | `/api/v1/accounts` | CUSTOMER (own) / ADMIN (all) | n/a |
| GET | `/api/v1/accounts/{id}` | Owner / ADMIN | n/a |
| GET | `/api/v1/accounts/{id}/entries` | Owner / ADMIN | n/a |
| GET | `/api/v1/accounts/{id}/balance` | Owner / ADMIN (`?mode=cached\|computed`) | n/a |
| POST | `/api/v1/deposits` | Owner / ADMIN | **Required** |
| POST | `/api/v1/withdrawals` | Owner / ADMIN | **Required** |
| POST | `/api/v1/transfers` | Source owner / ADMIN | **Required** |
| GET | `/api/v1/transactions/{id}` | Involved owner / ADMIN | n/a |
| POST | `/api/v1/transactions/{id}/reverse` | ADMIN | **Required** |
| POST | `/api/v1/admin/reconciliation/run` | ADMIN | No (creates a report) |
| GET | `/api/v1/admin/reconciliation/report` | ADMIN | n/a |
| GET | `/api/v1/admin/reconciliation/reports` | ADMIN | n/a |
| GET | `/api/v1/admin/audit` | ADMIN (`?entity=&entityId=&requestId=`) | n/a |
| GET | `/actuator/health` | Public (info and metrics require ADMIN) | n/a |

## Running Locally, Tests & Load Test

### 1. Run locally

`docker-compose.yml` reads safe dev defaults from [`.env.example`](.env.example), overridden by an optional untracked `.env`. For local development, set `SPRING_PROFILES_ACTIVE=dev` in your `.env` (the `prod` profile rejects placeholder secrets on purpose) and set `CORS_ALLOWED_ORIGINS=http://localhost:5173` if you run the frontend dev server.

```bash
docker compose up --build
```

- API: http://localhost:8080
- Swagger UI: http://localhost:8080/swagger-ui/index.html
- Health check: http://localhost:8080/actuator/health

### 2. Run the frontend

```bash
cd frontend
cp .env.example .env
npm install
npm run dev
```

Open http://localhost:5173 (the backend must be running on port 8080).

### 3. Run tests

Backend (115 tests: 61 unit + 54 integration/concurrency):

```bash
./mvnw test      # fast unit tests, no Docker required
./mvnw verify    # unit + Testcontainers integration tests + 80% JaCoCo gate
```

Optional 10x concurrency flakiness loop:

```bash
./mvnw failsafe:integration-test failsafe:verify -Dit.test=ConcurrencySuiteIT -Dconcurrency.iterations=10
```

Frontend (32 unit/component tests plus a Playwright end-to-end smoke test):

```bash
cd frontend
npm test
npm run test:e2e   # needs the backend running
```

### 4. Run the JMeter load test (loadtest profile)

```bash
docker compose -f docker-compose.yml -f docker-compose.loadtest.yml up --build -d
.\jmeter\run-load-test.ps1 -JMeterBin "C:\tools\apache-jmeter-5.6.3\bin\jmeter.bat"
```

(Linux/macOS: `./jmeter/run-load-test.sh`.) JMeter needs Java 21. See [docs/LOAD_TEST.md](docs/LOAD_TEST.md) for parameters and configuration.

## Engineering Decisions

- **Cached vs computed balance:** storing `accounts.cached_balance` next to immutable `ledger_entries` makes hot balance reads O(1) while invariants are still verified against `SUM(CREDIT) - SUM(DEBIT)` by reconciliation and `?mode=computed`. Both update in the same locked transaction.
- **Pessimistic vs optimistic locking:** ledger updates take `PESSIMISTIC_WRITE` (`SELECT ... FOR UPDATE`) because optimistic locking degrades into retry storms under hot-account contention. `@Version` stays on `Account` as a secondary safety net.
- **Ordered locking for deadlock avoidance:** involved UUIDs are sorted by lowercase hex string (`UUID::toString`), which matches PostgreSQL's unsigned UUID ordering rather than Java's signed `UUID.compareTo`, and locked in one `ORDER BY id ASC ... FOR UPDATE` query. This eliminates circular waits between opposing A->B and B->A transfers.
- **Redis fast path + PostgreSQL source of truth:** Redis `SET NX` absorbs duplicate bursts quickly. The in-progress marker has a short 60s TTL and PostgreSQL is checked before returning 409, so a crash between DB commit and Redis update cannot lock a key forever. If Redis is down, the `UNIQUE (initiated_by, idempotency_key)` constraint still prevents duplicates.
- **Append-only ledger with compensating reversals:** triggers block mutations on `ledger_entries` and `audit_log`. A mistake is corrected by posting a new `REVERSAL` transaction with opposite legs.
- **REPEATABLE READ reconciliation that never auto-fixes:** reconciliation runs in a read-only snapshot transaction, takes no row locks, and never blocks writers. Mismatches are reported (`DRIFT_DETECTED`), never silently patched, because auto-fixing would hide the bug that caused the drift.
- **Per-currency settlement contention and sharding path:** deposits and withdrawals lock `SYSTEM_SETTLEMENT_{CCY}`, which serializes external funding flows in one currency. Scaling would shard settlement accounts into N sub-accounts per currency while keeping the per-currency total at zero.
- **Connection pool sizing:** every in-flight money movement holds one HikariCP connection while waiting on row locks, so pool size caps write concurrency (default 20, integration tests 8, concurrency suite 32, load test 40, hosted demo 8).
- **Stateless JWT limits:** access tokens live 15 minutes and cannot be revoked mid-window without a per-request blocklist check. Logout and refresh-token reuse detection revoke the refresh-token family immediately.
- **HikariCP deadlock found by the concurrency suite:** `SettlementAccountService` originally used `Propagation.REQUIRES_NEW` inside deposit and withdrawal transactions, so threads holding connection #1 blocked waiting for connection #2 once concurrency reached the pool size. Switching to `REQUIRED` (safe because `ON CONFLICT DO NOTHING` does not poison the transaction) and pre-creating settlement accounts at startup removed the deadlock.
- **Money is never a float:** the database uses `NUMERIC(19,4)`, Java uses `BigDecimal`, and the frontend keeps amounts as strings and uses BigInt arithmetic.
- **Dependency security:** CI runs Trivy filesystem and image scans and fails on HIGH/CRITICAL findings. Vulnerable dependencies were fixed by upgrading (Spring Boot, PostgreSQL driver, Tomcat, Netty, Jackson). The only exceptions are documented in `.trivyignore` and [SECURITY.md](SECURITY.md) with a rationale and review date.

## Load Test Results

Benchmark recorded from `jmeter/report-20261209-151322` (50 funded setup accounts, 100 to 200 threads, 30s per scenario). See [docs/LOAD_TEST.md](docs/LOAD_TEST.md) and [loadtest-statistics-20261209-151322.json](docs/loadtest-statistics-20261209-151322.json).

- **Machine & Docker specs:** Intel Core i5-1035G1 @ 1.00GHz (4 cores / 8 logical), 7.74 GiB RAM, Windows 11 Home, Docker Desktop 29.10.1 (8 CPUs, 3.76 GiB VM RAM cap). Container limits (`docker-compose.loadtest.yml`): app 2.0 CPUs / 1536M (`DB_POOL_MAX_SIZE=40`), postgres 2.0 CPUs / 1G (`max_connections=250`), redis 1.0 CPU / 512M.
- **Co-location note:** JMeter and all three containers shared one laptop, so numbers are conservative.
- **Totals:** 13,793 samples, **0 errors (0.00%)**, 95.9 req/s (96.10 req/s in `statistics.json`), avg 1033 ms, p50 652 ms, p95 3497.59 ms, p99 8634.17 ms, max 20457 ms.
- **Teardown verification:** reconciliation `OK` (155 accounts checked, 0 mismatches, 0 unbalanced transactions, globally balanced) and the PostgreSQL zero-sum conservation check passed.

| Scenario / Sampler | Threads | Samples | Errors | Throughput (req/s) | Avg (ms) | p50 (ms) | p95 (ms) | p99 (ms) |
|---|---|---|---|---|---|---|---|---|
| Setup (admin login, 50x register/login/wallet/deposit) | 1 | 201 | 0 | n/a | n/a | n/a | n/a | n/a |
| A: Hot pair (A <-> B, 1.00) | 100 | 2804 | 0 | 91.11 | 996.29 | 730.0 | 2525.50 | 6418.44 |
| B: Spread transfer 1.00 (50 accounts) | 200 | 2172 | 0 | 66.72 | 2696.39 | 1706.0 | 8939.44 | 12820.83 |
| C1: Deposit original | 100 | 2317 | 0 | 75.11 | 857.73 | 805.0 | 1722.19 | 2231.28 |
| C2: Deposit duplicate replay | 100 | 2241 | 0 | 73.57 | 361.37 | 362.0 | 571.90 | 779.37 |
| D0: Mixed transfer | 100 (shared) | 1015 | 0 | 33.09 | 660.30 | 511.0 | 1780.79 | 2797.56 |
| D1: Mixed deposit | 100 (shared) | 1072 | 0 | 34.85 | 865.93 | 715.0 | 2276.14 | 2751.25 |
| D2: Mixed withdrawal | 100 (shared) | 950 | 0 | 30.96 | 834.85 | 692.0 | 2212.49 | 2816.47 |
| D3: Mixed balance read | 100 (shared) | 1020 | 0 | 33.53 | 392.91 | 339.0 | 900.74 | 1934.10 |
| Teardown: run reconciliation | 1 | 1 | 0 | 1.12 | 890.00 | 890.0 | 890.00 | 890.00 |
| **Total** | n/a | **13793** | **0** | **96.10** | **1033.58** | **652.0** | **3497.59** | **8634.17** |

### Bottleneck & latency analysis

- **Scenario B at 200 threads** (p95 8939 ms, max 20457 ms) was slower than Scenario A (hot pair, 100 threads). The bottleneck at 200 concurrency came from HikariCP connection queuing (pool of 40, up to 160 threads waiting) and CPU throttling under the app container's 2.0-CPU limit, not from row-lock contention.
- **Hot-pair locking alone did not dominate latency** at 100 threads: Scenario A sustained 91.11 req/s with p50 730 ms.
- **Settlement-row serialization on deposits and withdrawals (C1, D1, D2):** each operation locks the shared `SYSTEM_SETTLEMENT_USD` row alongside the customer wallet. By contrast, duplicate retries answered from Redis (C2, p50 362 ms) and cached balance reads (D3, p50 339 ms) avoid those row locks.

Correctness held throughout: zero errors, zero lost updates, and reconciliation `OK` after the run.

## Frontend

A React + TypeScript interface lives in [`frontend/`](frontend/README.md), so anyone can use wallets, deposits, transfers, idempotent retries, statements and the admin integrity check without curl or Swagger. See [frontend/README.md](frontend/README.md) for environment variables, scripts, Playwright steps and documented trade-offs.

**Screenshots**

<!-- Replace these with real images: ![Landing page](docs/screenshots/landing.png) -->
- Landing page and T-account illustration
- Dashboard with wallet cards and per-currency totals
- Send money confirmation and Retry demo replay notice
- Statement and double-entry transaction detail
- Admin Integrity Check and Audit Log

## Deployment

| Component | Host |
|---|---|
| Frontend | Vercel (`frontend/`, Vite) |
| Backend | Render Docker web service (Singapore) |
| PostgreSQL 16 | Render managed PostgreSQL |
| Redis-compatible cache | Render Key Value (Valkey) |

Production requires `SPRING_PROFILES_ACTIVE=prod` with unique secrets (placeholder `JWT_SECRET` or weak admin passwords make the app refuse to start). The backend's `CORS_ALLOWED_ORIGINS` must contain the exact deployed frontend URL (no trailing slash, no wildcard). Step-by-step instructions are in [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md).

## Known Limitations & Future Work

- **No multi-factor authentication:** email/password + JWT, with no TOTP or WebAuthn step-up.
- **No KMS-managed keys:** JWT signing uses a symmetric HMAC-SHA256 secret from `JWT_SECRET`.
- **Single Redis instance:** idempotency, rate limits and refresh sessions use one node (PostgreSQL still prevents duplicate charges if Redis fails).
- **No settlement account sharding:** same-currency deposits and withdrawals serialize on one settlement row.
- **No email verification:** registration returns a generic 202 to prevent email enumeration. A production system should add email verification.
- **Short-lived access tokens are not revocable:** they stay valid until their 15-minute expiry, even after logout.
- **Lockout can be abused:** an attacker who knows an email can trigger temporary lockouts (bounded per IP by rate limiting).
- **Money serialized as JSON numbers:** the API returns `BigDecimal` values as JSON numbers, and the frontend converts them with scale-4 BigInt arithmetic. Serializing amounts as strings is planned future work.
- **Demo abuse controls:** test deposits are capped per request but not per user per day.
- **Free-tier hosting:** cold starts after inactivity, and free database and instance terms may change or expire.

## Project docs

- [docs/PRD.md](docs/PRD.md): product requirements, user stories, metrics and scope
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md): tech stack, diagrams, schema, transfer flow and security design
- [docs/RULES.md](docs/RULES.md): hard ledger invariants, coding, testing, security and git rules
- [docs/DESIGN.md](docs/DESIGN.md): frontend design tokens, pages, flows and UI do's/don'ts
- [docs/TASKS.md](docs/TASKS.md): completed work, remaining checklist and future ideas
- [docs/MEMORY.md](docs/MEMORY.md): context, decisions, past fixes and gotchas for future sessions
- [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md): Render + PostgreSQL + Redis + Vercel deployment guide
- [docs/LOAD_TEST.md](docs/LOAD_TEST.md): JMeter benchmark results, specs and bottleneck analysis

## Documentation & License

- [docs/LOAD_TEST.md](docs/LOAD_TEST.md): JMeter benchmark results, specs and bottleneck analysis
- [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md): Render + PostgreSQL + Redis + Vercel deployment guide
- [frontend/README.md](frontend/README.md): frontend setup, environment variables and trade-offs
- [TESTING.md](TESTING.md): test architecture, JaCoCo gate and guarantee-to-test mapping
- [SECURITY.md](SECURITY.md): threat model, controls and known limitations
- [LICENSE](LICENSE): MIT License
