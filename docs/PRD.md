# LedgerLock Product Requirements (PRD)

Purpose: Defines what LedgerLock does, who uses it, its core user stories, and how correctness is measured.
Last updated: 2026-12-26

## Overview

LedgerLock is a concurrency-safe double-entry financial ledger engine with a demo web app.
It records fake money movements so every balance stays exact under parallel requests, retries, and cache outages.

## Who It Helps

- **Demo users / learners / recruiters:** Try double-entry wallets, transfers, and safe retries in a browser with fake money.
- **Backend engineers:** Review a working example of pessimistic lock ordering, dual-layer idempotency, PostgreSQL triggers, and snapshot reconciliation.
- **Admins:** Check ledger integrity across all accounts and inspect the append-only audit log.

## Problem Statement

Wallet and payment backends often fail silently when requests arrive at the same time:

- **Lost updates:** Two withdrawals read the same balance and both succeed, allowing overdrafts.
- **Deadlocks:** Two opposing transfers lock accounts in opposite orders and block each other.
- **Duplicate charges:** A client times out and retries the same transfer, moving money twice.
- **Corrupted history:** Direct edits to balance columns or float rounding break audit trails.

## Goals

- Keep every account balance equal to `SUM(CREDIT) - SUM(DEBIT)` at all times.
- Prevent deadlocks and negative balances on non-overdraft accounts even under heavy concurrency.
- Deduplicate retried money requests with per-user idempotency keys and request fingerprinting.
- Keep `ledger_entries` and `audit_log` append-only using PostgreSQL triggers.
- Detect balance or ledger drift through a read-only reconciliation check that never edits data.
- Provide a plain-language React UI so anyone can test the engine without curl or Swagger.

## Non-Goals

- Moving real money, connecting to banks, or handling PCI/KYC compliance.
- Multi-factor authentication (TOTP or WebAuthn).
- Currency conversion (FX) between different currencies.
- Automated repair of drifted balances (reconciliation only reports drift).
- Email delivery or email verification for signup.

## Core Features (User Stories)

### Authentication and Access Control
- As a new visitor, I can register with a display name, email, and 12+ character password and always receive a `CUSTOMER` account.
- As a user, I can log in to receive a 15-minute access token and a rotating refresh token.
- As a user, I can refresh my session safely; if an old refresh token is reused, the whole session is revoked.
- As a user, I can log out to revoke my refresh session immediately.
- As a customer, I am blocked (`403 Forbidden`) from viewing or transacting on accounts I do not own.
- As an admin, I can view all accounts, reverse posted transactions, run reconciliation, and read audit logs.

### Accounts (Wallets)
- As a customer, I can create `CUSTOMER_WALLET` accounts in `USD`, `EUR`, `INR`, or `GBP` starting at `0.0000`.
- As a customer, I can list my wallets (paginated) and read either the cached or computed balance (`?mode=cached|computed`).
- As a customer, I can view a paginated account statement ordered newest first.
- As the system, I pre-create one `SYSTEM_SETTLEMENT_{CCY}` account (`ASSET`, `allow_overdraft = true`) per supported currency for deposits and withdrawals.

### Transfers, Deposits, and Withdrawals
- As a customer, I can add fake test money to my wallet (`POST /api/v1/deposits`).
- As a customer, I can withdraw fake test money from my wallet (`POST /api/v1/withdrawals`).
- As a customer, I can send money from my wallet to another `ACTIVE` wallet in the same currency (`POST /api/v1/transfers`).
- As a user, I can inspect any transaction I am part of (`GET /api/v1/transactions/{id}`) and see its two equal `DEBIT` and `CREDIT` entries.

### Idempotency
- As a client, I must send an `Idempotency-Key` header on deposits, withdrawals, transfers, and reversals.
- As a client, retrying the same key and payload returns HTTP `200` with `Idempotent-Replayed: true` and does not move money again.
- As a client, reusing the same key with a different payload returns HTTP `422`.
- As a client, retrying while the first request is still running returns HTTP `409` with `Retry-After`.
- As an operator, if Redis is unavailable, PostgreSQL's `UNIQUE (initiated_by, idempotency_key)` constraint still blocks duplicates.

### Reversals
- As an admin, I can reverse a `POSTED` transaction (`POST /api/v1/transactions/{id}/reverse`).
- The reversal creates a new `REVERSAL` transaction with swapped `DEBIT`/`CREDIT` entries and marks the original `REVERSED`.
- Historical `ledger_entries` rows are never edited or deleted.

### Reconciliation and Audit Log
- As an admin, I can trigger reconciliation (`POST /api/v1/admin/reconciliation/run`) and inspect the latest report or report history.
- The reconciliation job also runs on a cron schedule (`RECONCILIATION_CRON`) with a Redis distributed lock.
- As an admin, I can filter the append-only audit log (`GET /api/v1/admin/audit`) by `entity`, `entityId`, and `requestId`.

### Rate Limiting and Abuse Protection
- As an operator, login attempts are rate-limited per IP and per email (default `5/min`) and accounts lock for `15` minutes after `5` failed attempts.
- As an operator, money-movement endpoints are rate-limited per user (default `30/min`) and general API traffic is rate-limited per IP (default `120/min`).
- If Redis is down, rate limiting falls back to a local in-memory limiter.

### React Web UI
- As a visitor, I can understand double-entry accounting on the landing page with an example T-account and mock statement.
- As a user, I can create wallets, add test money, confirm and send transfers, click **Retry demo** to prove idempotency, and inspect statements and T-account receipts.
- As an admin, I can run Integrity Check and search the Audit Log in the browser.

## Success Metrics (Measured)

Numbers come from the recorded JMeter run (`docs/LOAD_TEST.md`, `report-20261209-151322`) and the test suites (`README.md`, `TESTING.md`):

- **Load test volume:** `13,793` total requests (`201` setup requests included).
- **Load test error rate:** `0` errors (`0.00%`).
- **Peak concurrency tested:** `200` concurrent threads (Scenario B spread transfers).
- **Overall throughput:** `95.9` req/s live summariser (`96.10` req/s in `statistics.json`).
- **Post-load reconciliation:** `OK`, `155` accounts checked, `0` drift (`0` mismatched accounts, `0` unbalanced transactions, per-currency totals all `0.0000`).
- **Backend tests:** `115` tests (`61` unit + `54` integration/concurrency, with an `80%` JaCoCo line-coverage gate on `service`, `security`, and `domain.*`).
- **Frontend tests:** `32` Vitest unit/component tests across `11` test files, plus a Playwright end-to-end smoke test.

## Out of Scope / Future Ideas

- Multi-factor authentication (TOTP / WebAuthn).
- KMS/HSM-managed asymmetric JWT signing keys with automatic rotation.
- Access-token blocklist for instant mid-window revocation after logout.
- Email verification flow after registration.
- Settlement account sharding (splitting `SYSTEM_SETTLEMENT_{CCY}` into N sub-accounts per currency to reduce lock contention).
- Serializing money amounts as JSON strings instead of JSON numbers in API responses.
- Per-user daily caps on fake test deposits.
- High-availability Redis cluster instead of a single Redis/Valkey node.
- Multi-currency FX conversion entries.
