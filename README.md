# LedgerLock

[![LedgerLock CI](https://github.com/OWNER/REPO/actions/workflows/ci.yml/badge.svg)](https://github.com/OWNER/REPO/actions/workflows/ci.yml)

Double-entry financial ledger engine built with **Java 21**, **Spring Boot 3.4.5**, **PostgreSQL 16**, **Redis 7**, **Flyway**, and **Spring Security (JWT)**.

## Quick Start (`docker compose up --build`)

```bash
docker compose up --build
```

- Uses safe dev defaults from [`.env.example`](.env.example) automatically (override with an untracked `.env` for custom credentials).
- Exposes Swagger UI in non-`prod` profiles at `http://localhost:8080/swagger-ui.html`.

## Engineering Decisions (Summary)

- **Sign Convention (`SUM(CREDIT) - SUM(DEBIT)`)**: Credits increase balances, debits decrease balances; system settlement accounts (`ASSET`, `allow_overdraft = true`) mirror net customer inflows (`USD`, `EUR`, `INR`, `GBP` pre-created at startup, with lazy `ON CONFLICT DO NOTHING` fallback).
- **Deadlock-Free Locking**: Multi-account writes sort UUIDs by `UUID::toString` to match PostgreSQL `ORDER BY id ASC ... FOR UPDATE`.
- **Connection Pool Sizing**: Every ledger request holds one database connection while waiting on PostgreSQL row locks, so HikariCP pool size directly caps effective write concurrency without risking pool exhaustion (no nested `REQUIRES_NEW` inside money movements; default app pool `20`, test default `8`, concurrency suite `32`, load-test override `40`).
- **Dual-Layer Idempotency**: Per-caller Redis `SET NX` fast path (`IN_PROGRESS` 60s TTL, `COMPLETED` 24h TTL) backed authoritatively by PostgreSQL `UNIQUE (initiated_by, idempotency_key)`.
- **Non-Blocking Reconciliation**: Snapshot audits run under `READ ONLY` + `REPEATABLE READ` isolation so MVCC avoids row locks and never blocks transactions.

## Documentation

- [TESTING.md](TESTING.md) — Test architecture, coverage targets, and guarantee matrix
- [SECURITY.md](SECURITY.md) — Threat model, controls, and known limitations
- [docs/LOAD_TEST.md](docs/LOAD_TEST.md) — JMeter benchmark suite (`loadtest` profile)
