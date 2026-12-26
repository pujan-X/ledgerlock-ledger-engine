# LedgerLock Tasks & Status

Purpose: Tracks completed milestones, active checks, remaining tasks, and future ideas.
Last updated: 2026-12-26

## Done

### Backend Phases 1–8
- [x] Phase 1: Project scaffold, PostgreSQL 16 schema, Flyway `V1`–`V3`, Testcontainers setup.
- [x] Phase 2: Registration, login, JWT access tokens (15 min), BCrypt, seeded admin, account endpoints, RBAC (`403` on non-owned accounts).
- [x] Phase 3: Core double-entry ledger (deposits, withdrawals, transfers), canonical UUID lock ordering, `SYSTEM_SETTLEMENT_{CCY}` accounts, audit rows.
- [x] Phase 4: Scoped dual-layer idempotency (`V4`, Redis `SET NX` + PostgreSQL fallback, `60s` in-progress TTL), compensating reversals, RFC 7807 `GlobalExceptionHandler`.
- [x] Phase 5: Read-only `REPEATABLE READ` reconciliation (`V5`), cron scheduler with Redis lock, `requestId` MDC JSON logging, audit log API, Actuator + Micrometer metrics.
- [x] Phase 6: Full test suite (`115` backend tests: `61` unit + `54` integration/concurrency), singleton Testcontainers, DB invariant tests, property-style test, API contract tests, `80%` JaCoCo gate, `TESTING.md`.
- [x] Phase 7: `loadtest` profile, `docker-compose.loadtest.yml`, JMeter test plan & scripts, multi-stage `Dockerfile`, GitHub Actions CI, Trivy scans, Dependabot, Swagger polish.
- [x] Phase 8: `README.md`, `docs/DEPLOYMENT.md`, `docs/LOAD_TEST.md`, `SECURITY.md`, `LICENSE`.

### Security Hardening & Fixes
- [x] Bucket4j rate limiting (Redis + local in-memory fallback), 5-failure 15-min account lockout (`V6`), dummy BCrypt timing guard, generic `202` registration.
- [x] Refresh-token rotation with reuse detection and session-family revocation on logout.
- [x] Password policy (12+ chars, common list, no email substring), strict security headers, 64 KB body limit, JSON depth cap, `LogMasker`.
- [x] `ProdSecurityValidator` rejects weak `ADMIN_PASSWORD`, placeholder `JWT_SECRET`, and `prod` + `loadtest` combined.
- [x] Reconciliation discrepancies capped at `1,000` with `total_discrepancy_count` (`V6`).
- [x] Trusted reverse-proxy client IP handling (`server.forward-headers-strategy=native` + `TRUSTED_PROXY_REGEX`).
- [x] Dependency & Alpine CVE upgrades (Spring Boot `3.5.16`, PostgreSQL driver `42.7.12`, Tomcat `10.1.63`, Netty `4.1.142.Final`, Jackson `2.21.10`, `react-router` `7.18.8`, daily `APK_CACHE_BUST` in `Dockerfile`).
- [x] Documented two unpatched Spring Framework `6.2.19` CVEs (`CVE-2026-47884`, `CVE-2026-47890`) in `.trivyignore` and `SECURITY.md`.

### Load Testing, Docker & CI
- [x] JMeter full run completed (`report-20261209-151322`: `13,793` requests, `0` errors, `155` accounts reconciled `OK`, SQL conservation passed).
- [x] Multi-stage Java 21 `Dockerfile` using `maven:3.9-eclipse-temurin-21-alpine` + `eclipse-temurin:21-jre-alpine`, non-root user `1001`, layered jar, healthcheck, `APK_CACHE_BUST`.
- [x] GitHub Actions CI (`.github/workflows/ci.yml`) running unit tests, `mvn -B verify`, Docker build, Trivy `fs` + `image` scans, and frontend CI.
- [x] Dependabot (`.github/dependabot.yml`) configured with weekly updates and major-version ignores.

### Frontend & Deployment
- [x] React 18 + Vite + TypeScript strict app in `frontend/` (`32` Vitest tests, Playwright E2E smoke test).
- [x] Restyled UI ("ledger book, modernised": Ink Navy, Warm Paper, Brass, T-account motif, responsive `360px`–`1536px`).
- [x] Favicon (`frontend/public/favicon.png`) and Google Form feedback link configured.
- [x] Vercel config (`frontend/vercel.json`) with SPA rewrite and strict security headers; `netlify.toml` retained as alternative.
- [x] Deployed frontend to Vercel (`https://ledgerlock-two.vercel.app`) and backend + PostgreSQL + Valkey/Redis to Render (`https://ledgerlock-ledger-engine.onrender.com`).

## In Progress

- [ ] Review and verify the ignored Spring Boot `3.5.16` / Spring Framework `6.2.19` CVEs in `.trivyignore`: `CVE-2026-59414` (review `2027-01-31`), `CVE-2026-47884`, `CVE-2026-47890`, `CVE-2026-59313`, `CVE-2026-47889`, and `CVE-2026-59282` (review `2027-06-30`).
- [ ] Plan migration to Spring Boot 4.x / Spring Framework 7.x, since 3.5.x has no free security fixes.
- [ ] Re-check `io.jsonwebtoken:jjwt` for a fixed release addressing `CVE-2026-142242` (review date: `2027-03-31`).
- [ ] Merge safe Dependabot PRs one at a time after CI passes.

## Next

- [ ] Rotate the Render PostgreSQL password and update `DB_URL` / `DB_PASSWORD` (if applicable) in Render environment settings.
- [ ] Confirm there are no Redis connection warnings in Render backend logs.
- [ ] Add real screenshots to `README.md` and `frontend/README.md` (replace placeholder bullets).
- [ ] Record a short demo video walking through signup, deposit, transfer, Retry demo, statement, and Integrity Check.
- [ ] Fill in GitHub repository **About** description and topics.
- [ ] Re-run `npm run test:e2e` inside `frontend/` against a live Docker Compose stack after the `react-router@7.18.8` upgrade.
- [ ] Decide whether to address remaining `npm audit` findings outside `react-router` (`zod < 4.6.6` high; dev-only `vitest` / `tinypool` critical).

## Ideas Later

- [ ] Add an admin-only Reversal button and modal on `TransactionDetailPage.tsx` (calling the existing `reverseTransaction` API client method).
- [ ] Serialize money amounts as JSON strings instead of JSON numbers in API responses.
- [ ] Shard `SYSTEM_SETTLEMENT_{CCY}` accounts per currency to reduce contention on deposits and withdrawals.
- [ ] Add email verification on registration so users can confirm signup without allowing email enumeration.
- [ ] Add MFA (TOTP / WebAuthn) and KMS-managed asymmetric JWT signing keys.
- [ ] Add an access-token revocation blocklist or shorter access-token TTL.
- [ ] Add per-user daily caps on fake test deposits.
