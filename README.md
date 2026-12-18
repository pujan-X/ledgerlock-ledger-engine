# LedgerLock

[![LedgerLock CI](https://github.com/pujan-x/ledgerlock-ledger-engine/actions/workflows/ci.yml/badge.svg)](https://github.com/pujan-x/ledgerlock-ledger-engine/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![Java 21](https://img.shields.io/badge/Java-21-orange.svg)](#tech-stack)

A double-entry financial ledger engine engineered for strict correctness under concurrency, client retries, and database failures.

---

## Why LedgerLock Exists

Most backend bugs in payment and wallet systems are silent data-corruption bugs that never show up in sequential integration tests:

1. **Lost Updates (`read-modify-write` race)**: Two concurrent withdrawals both read `$100.00`, both see sufficient funds, and both write back `$50.00` — creating `$50.00` out of thin air.
2. **Cyclic Deadlocks**: Transfer `A -> B` locks account `A` then requests `B`, while concurrent transfer `B -> A` locks `B` and requests `A`. Under real load, database deadlock victims fail transactions and cause retry storms.
3. **Retry Double-Spends**: Mobile and webhook clients time out on slow responses and retry the same `POST /transfers` payload, debiting a user twice unless idempotency is scoped, fingerprinted, and backed by an authoritative unique constraint.
4. **Silent History Corruption & Float Drift**: Storing mutable balance columns without an immutable journal, using binary floating-point math, or patching broken rows directly makes audits impossible and allows rounding errors to accumulate.

**How LedgerLock solves all four:**
- Every money movement records an immutable transaction and two balanced double-entry legs (`DEBIT` and `CREDIT`) where every account balance equals `SUM(CREDIT) - SUM(DEBIT)`.
- Multi-account operations sort involved UUIDs canonically (`UUID::toString`) to match PostgreSQL `ORDER BY id ASC ... FOR UPDATE`, eliminating circular lock waits by construction while validating balances only after row locks are held.
- Per-caller idempotency combines a Redis `SET NX` fast path (`60s` in-progress TTL, `24h` completion TTL) with an authoritative PostgreSQL `UNIQUE (initiated_by, idempotency_key)` constraint so Redis outages never cause duplicate charges or dropped requests.
- PostgreSQL `BEFORE UPDATE OR DELETE` triggers enforce append-only immutability on `ledger_entries` and `audit_log`, a `DEFERRABLE INITIALLY DEFERRED` constraint trigger rejects unbalanced transactions on commit, and a `CHECK` constraint blocks negative balances on non-overdraft accounts even if Java validation is bypassed.

---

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
- **Double-entry accounting**: Credit-positive ledger (`SUM(CREDIT) - SUM(DEBIT)`), `NUMERIC(19, 4)` fixed-point scale (up to `999,999,999,999,999.9999`), pre-created `SYSTEM_SETTLEMENT_{CCY}` accounts (`USD`, `EUR`, `INR`, `GBP`) plus race-safe lazy creation via `ON CONFLICT DO NOTHING`.
- **Deadlock-free pessimistic locking**: Canonical ascending UUID lock acquisition in a single `ORDER BY id ASC ... FOR UPDATE` query.
- **Dual-layer scoped idempotency**: Caller-scoped `Idempotency-Key` with SHA-256 canonical request fingerprinting, `422 IDEMPOTENCY_KEY_REUSED` payload-mismatch detection, `409 IDEMPOTENCY_IN_PROGRESS` (`Retry-After`), `200 Idempotent-Replayed: true` replay, and automatic PostgreSQL fallback during Redis outages.
- **Compensating reversals**: Admin-only atomic reversals creating mirrored `REVERSAL` entries and marking the original transaction `REVERSED` without editing historical rows.
- **Snapshot reconciliation & audit trail**: `READ ONLY + REPEATABLE READ` verification checking cached vs computed balances, latest `balance_after`, per-transaction balance, global debit/credit equality, and per-currency zero-sum conservation; append-only `audit_log` populated with MDC `requestId`.
- **Security hardening**: Stateless JWT authentication (15m access tokens), refresh-token family rotation with reuse detection, BCrypt password hashing, 5-failure 15-minute account lockout, Bucket4j rate limiting (Redis + local fallback), strict security headers, JSON nesting/size bounds, and masked PII logs.

### Tech Stack

| Layer | Technology |
|---|---|
| Language & Runtime | Java 21 (Eclipse Temurin) |
| Framework | Spring Boot 3.5.16 (Web, Validation, Security, Data JPA, Data Redis, Actuator) |
| Database & Migrations | PostgreSQL 16 + Flyway (`V1`–`V6`) |
| Cache / Coordination | Redis 7 + Lettuce |
| Rate Limiting | Bucket4j 8.14.0 (`bucket4j_jdk17-core`, `bucket4j_jdk17-lettuce`) |
| Auth & Tokens | Spring Security + JJWT 0.12.6 (HMAC-SHA256) |
| API Docs & Logging | springdoc-openapi 2.8.6 (Swagger UI) + Logstash Logback JSON Encoder 8.0 |
| Testing & Coverage | JUnit 5, MockMvc/TestRestTemplate, Testcontainers 1.21.4, Surefire, Failsafe, JaCoCo 0.8.12 |
| Load & Security Tooling | Apache JMeter 5.6.3, Docker multi-stage `layertools`, GitHub Actions, Trivy, Dependabot |

---

## API Overview

Interactive documentation is available at `/swagger-ui.html` (and OpenAPI spec at `/v3/api-docs`) in non-`prod` profiles (or when `SWAGGER_ENABLED=true`). All errors return RFC 7807 `application/problem+json` including stable `code`, `requestId`, and `timestamp` fields.

| Method | Path | Required Role | Idempotent (`Idempotency-Key`) |
|---|---|---|---|
| `POST` | `/api/v1/auth/register` | Public | No (returns `202` non-enumerating) |
| `POST` | `/api/v1/auth/login` | Public | No |
| `POST` | `/api/v1/auth/refresh` | Public | Rotating refresh token |
| `POST` | `/api/v1/auth/logout` | Public | Yes (revokes session family) |
| `POST` | `/api/v1/accounts` | `CUSTOMER` (`CUSTOMER_WALLET` only) / `ADMIN` (any type) | No |
| `GET` | `/api/v1/accounts` | `CUSTOMER` (own) / `ADMIN` (all) | Yes |
| `GET` | `/api/v1/accounts/{id}` | Owner / `ADMIN` | Yes |
| `GET` | `/api/v1/accounts/{id}/entries` | Owner / `ADMIN` | Yes |
| `GET` | `/api/v1/accounts/{id}/balance` | Owner / `ADMIN` (`?mode=cached\|computed`) | Yes |
| `POST` | `/api/v1/deposits` | Owner / `ADMIN` | **Required header** |
| `POST` | `/api/v1/withdrawals` | Owner / `ADMIN` | **Required header** |
| `POST` | `/api/v1/transfers` | Source Owner / `ADMIN` | **Required header** |
| `GET` | `/api/v1/transactions/{id}` | Involved Owner / `ADMIN` | Yes |
| `POST` | `/api/v1/transactions/{id}/reverse` | `ADMIN` | **Required header** |
| `POST` | `/api/v1/admin/reconciliation/run` | `ADMIN` | No (creates report) |
| `GET` | `/api/v1/admin/reconciliation/report` | `ADMIN` | Yes |
| `GET` | `/api/v1/admin/reconciliation/reports` | `ADMIN` | Yes |
| `GET` | `/api/v1/admin/audit` | `ADMIN` (`?entity=&entityId=&requestId=`) | Yes |
| `GET` | `/actuator/health` | Public (`info` & `metrics` require `ADMIN`) | Yes |

---

## Running Locally, Tests & Load Test

### 1. Run Locally (`docker compose up --build`)
No manual `.env` creation is required for local dev startup (`docker-compose.yml` reads safe dev defaults from [`.env.example`](.env.example), overridden by an optional untracked `.env`):

```bash
docker compose up --build
```

- App: `http://localhost:8080`
- Swagger UI: `http://localhost:8080/swagger-ui.html`
- Health Check: `http://localhost:8080/actuator/health`

### 2. Run Tests
- **Fast unit tests (Maven Surefire, no Docker required):**
  ```bash
  ./mvnw test
  ```
- **Full verification suite (Surefire + Testcontainers Failsafe `*IT` + 80% JaCoCo gate):**
  ```bash
  ./mvnw verify
  ```
- **Optional 10x concurrency flakiness loop:**
  ```bash
  ./mvnw failsafe:integration-test failsafe:verify -Dit.test=ConcurrencySuiteIT -Dconcurrency.iterations=10
  ```

### 3. Run JMeter Load Test (`loadtest` profile)
```powershell
docker compose -f docker-compose.yml -f docker-compose.loadtest.yml up --build -d
.\jmeter\run-load-test.ps1 -JMeterBin "C:\tools\apache-jmeter-5.6.3\bin\jmeter.bat"
```
(Linux/macOS: `./jmeter/run-load-test.sh`). See [docs/LOAD_TEST.md](docs/LOAD_TEST.md) for all parameters and benchmark configuration.

---

## Engineering Decisions

- **Cached vs. computed balance**: Storing `accounts.cached_balance` alongside immutable `ledger_entries` makes hot balance reads `O(1)` while still validating invariants against `SUM(CREDIT) - SUM(DEBIT)` on reconciliation runs and `?mode=computed` queries. Both update inside the same locked transaction.
- **Pessimistic vs. optimistic locking**: Ledger updates acquire `PESSIMISTIC_WRITE` (`SELECT ... FOR UPDATE`) because optimistic locking (`@Version`) degrades into high failure/retry storms under hot-account contention (`Scenario A`). `@Version` stays on `Account` as a secondary safety net.
- **Ordered locking for deadlock avoidance**: Multi-account operations sort involved UUIDs using lowercase hex string order (`UUID::toString`) — matching PostgreSQL's unsigned UUID comparison rather than Java's signed `UUID.compareTo` — and lock them in a single `ORDER BY id ASC ... FOR UPDATE` query. This eliminates circular waits across opposing `A->B` and `B->A` transfers.
- **Redis fast path + PostgreSQL source of truth**: Redis `SET NX` absorbs concurrent duplicate bursts quickly (`IN_PROGRESS` uses a short 60s TTL and checks PostgreSQL before issuing `409` to avoid a permanent lock if a node crashes between DB commit and Redis update). If Redis is down, requests fall through cleanly to PostgreSQL's `UNIQUE (initiated_by, idempotency_key)` constraint.
- **Append-only ledger with compensating reversals**: `BEFORE UPDATE OR DELETE` triggers block mutations on `ledger_entries` and `audit_log`. Reversing a mistake posts a new `REVERSAL` transaction with opposite legs and marks `transactions.status = 'REVERSED'`.
- **`REPEATABLE READ` reconciliation that never auto-fixes**: `ReconciliationService` executes inside a `READ ONLY` + `REPEATABLE READ` transaction so PostgreSQL's MVCC snapshot sees one consistent cut across accounts, entries, and transactions without taking row locks or blocking writers. Mismatches are reported (`DRIFT_DETECTED`) rather than silently patched.
- **Per-currency settlement contention & sharding path**: Deposits and withdrawals lock `SYSTEM_SETTLEMENT_{CCY}` (`ASSET`, `allow_overdraft=true`), which serializes concurrent external funding flows in the same currency. Horizontal scaling would shard settlement accounts into `N` sub-accounts per currency (e.g., `SYSTEM_SETTLEMENT_USD_0..N` chosen by wallet hash or round-robin), keeping total balance per currency equal to `0` across shards.
- **Connection pool sizing**: Because every in-flight money movement holds one HikariCP connection while waiting on PostgreSQL row locks, pool size caps effective write concurrency (`default = 20`, integration test default = `8`, `ConcurrencySuiteIT = 32`, `loadtest = 40`).
- **Stateless JWT limits**: Access tokens expire after 15 minutes and cannot be revoked mid-window without adding a stateful blocklist check on every request; `POST /auth/logout` and refresh-token reuse detection immediately revoke the Redis refresh-token family to block all further token refreshes.
- **HikariCP deadlock caught by the concurrency suite**: `SettlementAccountService.getOrCreateSettlementAccountId` initially used `Propagation.REQUIRES_NEW` inside `@Transactional` deposits and withdrawals, causing worker threads holding Connection #1 to block trying to borrow Connection #2 when concurrency reached pool size. Switching to `Propagation.REQUIRED` (safe because `ON CONFLICT DO NOTHING` never poisons PostgreSQL transactions) plus pre-creating `USD`, `EUR`, `INR`, and `GBP` settlement accounts at startup eliminated the pool deadlock completely.

---

## Load Test Results

Full benchmark recorded from `jmeter\report-20261209-151322` (`50` funded setup accounts, `100`–`200` threads, `30s` per scenario; see [docs/LOAD_TEST.md](docs/LOAD_TEST.md) and [loadtest-statistics-20261209-151322.json](docs/loadtest-statistics-20261209-151322.json)):

- **Machine & Docker Specs**: `Intel(R) Core(TM) i5-1035G1 CPU @ 1.00GHz` (`4` cores / `8` logical processors), `7.74 GiB` RAM, Windows 11 Home (`64-bit`), Docker Desktop `29.10.1` (`8` CPUs, `3.76 GiB` VM RAM cap). Container limits (`docker-compose.loadtest.yml`): `app` `2.0` CPUs / `1536M` (`DB_POOL_MAX_SIZE=40`), `postgres` `2.0` CPUs / `1G` (`max_connections=250`), `redis` `1.0` CPU / `512M`.
- **Co-location Note**: JMeter and all three containers shared the same laptop, so numbers are conservative due to shared host CPU scheduling, virtualization overhead, and client GC.
- **Totals**: `totalSamples=13793`, `errorRate=0.00%` (`0` errors), overall live summariser throughput `95.9 req/s` (`96.10` req/s in `statistics.json`), `avg 1033 ms` (`1033.58 ms` in JSON), `min 6 ms`, `p50 652 ms`, `p95 3497.59 ms`, `p99 8634.17 ms`, `max 20457 ms`, `setupSamples=201`.
- **Teardown Verification**: `reconciliation=OK` (`accountsChecked=155`, `mismatchedAccounts=0`, `unbalancedTransactions=0`, `globalBalanced=true`, `HTTP_409=0`, `HTTP_422=0`) and PostgreSQL SQL zero-sum conservation check `PASSED`.

| Scenario / Sampler | Threads | Samples | Errors | Throughput (req/s) | Avg (ms) | p50 (ms) | p95 (ms) | p99 (ms) |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| **Setup (Admin Login, 50x Register/Login/Wallet/Deposit)** | 1 | 201 | 0 | — | — | — | — | — |
| **Scenario A: Hot Pair (`A <-> B`, 1.00)** | 100 | 2804 | 0 | 91.11 | 996.29 | 730.0 | 2525.50 | 6418.44 |
| **Scenario B: Spread Transfer 1.00 (50 accts)** | 200 | 2172 | 0 | 66.72 | 2696.39 | 1706.0 | 8939.44 | 12820.83 |
| **Scenario C1: Deposit Original** | 100 | 2317 | 0 | 75.11 | 857.73 | 805.0 | 1722.19 | 2231.28 |
| **Scenario C2: Deposit Duplicate Replay** | 100 | 2241 | 0 | 73.57 | 361.37 | 362.0 | 571.90 | 779.37 |
| **Scenario D0: Mixed Transfer** | 100 (shared) | 1015 | 0 | 33.09 | 660.30 | 511.0 | 1780.79 | 2797.56 |
| **Scenario D1: Mixed Deposit** | 100 (shared) | 1072 | 0 | 34.85 | 865.93 | 715.0 | 2276.14 | 2751.25 |
| **Scenario D2: Mixed Withdrawal** | 100 (shared) | 950 | 0 | 30.96 | 834.85 | 692.0 | 2212.49 | 2816.47 |
| **Scenario D3: Mixed Balance Read** | 100 (shared) | 1020 | 0 | 33.53 | 392.91 | 339.0 | 900.74 | 1934.10 |
| **Teardown: Run Reconciliation** | 1 | 1 | 0 | 1.12 | 890.00 | 890.0 | 890.00 | 890.00 |
| **Total** | — | **13793** | **0** | **96.10** *(95.9 summariser)* | **1033.58** | **652.0** | **3497.59** | **8634.17** |

### Bottleneck & Latency Analysis

- **Why latency spikes at 200 concurrent threads (`Scenario B`, `p95=8939.44 ms`, `p99=12820.83 ms`, `max=20457 ms`)**: `Scenario B` (transfers only across `50` accounts at `200` threads) was slower than `Scenario A` (hot pair at `100` threads), showing the bottleneck at `200` concurrency came from **HikariCP connection queuing (`DB_POOL_MAX_SIZE=40`, leaving up to `160` threads waiting for a DB connection)** and **CPU throttling under the `app` container's `2.0`-CPU limit** (`docker-compose.loadtest.yml`), rather than row-lock contention.
- **Hot-pair contention at 100 threads (`Scenario A`)**: Hot-pair locking alone did not dominate latency at `100` threads (`Scenario A` sustained `91.11` req/s with `p50=730.0 ms`, faster than `Scenario B`'s `66.72` req/s at `200` threads).
- **System settlement serialization on deposits and withdrawals (`C1`, `D1`, `D2`)**: Every `POST /deposits` and `POST /withdrawals` operation in `C1`, `D1`, and `D2` locks the shared `SYSTEM_SETTLEMENT_USD` row alongside the customer wallet, serializing concurrent deposits and withdrawals on that single settlement row (`p50=805.0 ms` on `C1`, `715.0 ms` on `D1`, `692.0 ms` on `D2`). By contrast, duplicate retries served from Redis (`C2`, `p50=362.0 ms`, `p99=779.37 ms`) and cached balance reads (`D3`, `p50=339.0 ms`) bypass PostgreSQL row locks completely.

---

## Frontend

A beginner-friendly React + TypeScript web interface lives in [`frontend/`](frontend/README.md) so anyone can test wallets, deposits, double-entry transfers, idempotent retries (**Retry demo**), chronological statements, and admin reconciliation visually without using `curl` or Swagger.

- **Run locally** (with the backend running on `http://localhost:8080`):
  ```bash
  cd frontend
  cp .env.example .env
  npm install
  npm run dev
  ```
- **Production CORS & Netlify deployment**: Configured in [`netlify.toml`](netlify.toml) with SPA redirects and strict security headers (`Content-Security-Policy`). In production, the backend's `CORS_ALLOWED_ORIGINS` **must** contain the exact deployed frontend URL (no trailing slash, no wildcard).
- **Screenshots (Placeholders)**:
  - `[Placeholder: Landing page & two-column T-account illustration]`
  - `[Placeholder: Dashboard, wallet cards & per-currency totals]`
  - `[Placeholder: Send Money confirmation & Retry Demo replay banner]`
  - `[Placeholder: Statement table & double-entry Transaction Detail]`
  - `[Placeholder: Admin Integrity Check & Audit Log]`

See [`frontend/README.md`](frontend/README.md) for all environment variables, scripts, Playwright E2E steps, and documented trade-offs.

---

## Known Limitations & Future Work

- **No Multi-Factor Authentication (MFA)**: Credentials rely on email/password + JWT without TOTP or WebAuthn step-up verification.
- **No KMS-Managed Keys**: JWT signing uses a symmetric HMAC-SHA256 secret from `JWT_SECRET` rather than KMS/HSM asymmetric key management and automated rotation.
- **Single Redis Instance**: Idempotency caching, rate limits, and refresh sessions run against a single Redis node (PostgreSQL prevents duplicate charges if Redis fails).
- **No Settlement Account Sharding**: High-rate same-currency deposits/withdrawals serialize on a single `SYSTEM_SETTLEMENT_{CCY}` row.
- **No Out-of-Band Email Verification**: `POST /api/v1/auth/register` returns `202 Accepted` for both new and existing emails to prevent enumeration; production deployments should pair this with email verification.
- **Non-Revocable Short-Lived Access Tokens**: Stateless JWT access tokens remain valid until their 15-minute expiry even after logout or refresh reuse revocation.
- **Targeted Lockout Abuse**: Five wrong passwords lock an account for 15 minutes; an attacker knowing a victim's email can trigger temporary lockouts (bounded per IP by rate limiting).

---

## Documentation & License

- [docs/LOAD_TEST.md](docs/LOAD_TEST.md) — Full JMeter benchmark results, specs, and bottleneck analysis
- [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md) — Step-by-step Render + PostgreSQL + Redis production deployment guide
- [TESTING.md](TESTING.md) — Test suite architecture, JaCoCo gate, and guarantee-to-test mapping
- [SECURITY.md](SECURITY.md) — Threat model, implemented controls, and security assumptions
- [LICENSE](LICENSE) — MIT License
