# LedgerLock Project Memory

Purpose: Gives future AI sessions concise project context, live URLs, locked decisions, past fixes, and local gotchas.
Last updated: 2026-12-26

## Project Summary & Current Status

LedgerLock is a concurrency-safe double-entry financial ledger engine built with Java 21, Spring Boot `3.5.16`, PostgreSQL 16 (Flyway `V1`–`V6`), Redis/Valkey, and a React 18 + TypeScript + Vite frontend. All 8 backend phases, security hardening, load testing, Docker/CI pipelines, and the restyled React UI are complete and deployed. Backend has `115` tests (`61` unit + `54` integration/concurrency, `80%` JaCoCo gate); frontend has `32` Vitest tests plus a Playwright E2E smoke test.

## Live URLs

- **Frontend (Vercel):** `https://ledgerlock-two.vercel.app`
- **Backend API (Render):** `https://ledgerlock-ledger-engine.onrender.com`
- **Health check:** `https://ledgerlock-ledger-engine.onrender.com/actuator/health`
- **GitHub repo:** `https://github.com/pujan-X/ledgerlock-ledger-engine`

## Decisions Already Made (Do Not Re-Debate)

- **Sign convention:** Balance = `SUM(CREDIT) - SUM(DEBIT)`. Deposits debit `SYSTEM_SETTLEMENT_{CCY}` and credit the wallet; withdrawals do the reverse.
- **Locking:** `PESSIMISTIC_WRITE` (`SELECT ... FOR UPDATE`) in a single `ORDER BY id ASC` query sorted by `UUID::toString` (matches PostgreSQL unsigned UUID order; Java's `UUID.compareTo` is signed).
- **Idempotency:** Dual-layer — Redis `SET NX` fast path (`60s` `IN_PROGRESS` TTL, `24h` `COMPLETED` TTL) with PostgreSQL `UNIQUE (initiated_by, idempotency_key)` as the source of truth. Always check DB before returning `409`.
- **Append-only ledger:** DB triggers block `UPDATE`/`DELETE` on `ledger_entries` and `audit_log`. Mistakes use compensating `REVERSAL` transactions.
- **Reconciliation:** `READ ONLY` + `REPEATABLE READ` MVCC snapshot. Reports drift (`DRIFT_DETECTED`), never auto-fixes balances. Discrepancies JSONB capped at `1,000` with `total_discrepancy_count`.
- **Deployment split:** Frontend on **Vercel** (`frontend/vercel.json`, `netlify.toml` kept as alternative); backend, PostgreSQL, and Valkey/Redis on **Render**.
- **Stay on Java 21 & Spring Boot 3.x:** Dependabot ignores major bumps for Spring Boot, Spring Framework, springdoc, Testcontainers, `eclipse-temurin`, and `maven`.
- **Frontend router:** Migrated from `react-router-dom` `6.x` to unified `react-router` `7.18.8` (fixes `CVE-2026-139998`). Use `void navigate(...)` to satisfy `@typescript-eslint/no-floating-promises`.
- **Frontend styling:** "Ledger book, modernised" (`#0B1B2B` ink navy, `#F6F3EC` warm paper, `#B7791F` brass). Green is only for `Balanced`/`OK`; red is only for errors/`Money out`.
- **Feedback form:** Default URL in `frontend/src/config/env.ts` is `https://forms.gle/9odokcGBZFX5P1uD7` (overridable via `VITE_FEEDBACK_URL`).

## Known Issues & Past Fixes

- **Testcontainers Docker API version:** Pinned `<testcontainers.version>1.21.4</testcontainers.version>` in `pom.xml` so CI and newer Docker Engine versions work without local Docker config overrides.
- **JMeter requires Java 21:** `jmeter/run-load-test.ps1` checks for Java 21 and fails early if the shell uses a different JDK.
- **HikariCP nested connection deadlock:** `SettlementAccountService` originally used `Propagation.REQUIRES_NEW` inside deposit/withdrawal transactions, exhausting the pool when threads equaled pool size. Fixed by switching to `REQUIRED` with `ON CONFLICT DO NOTHING` and pre-creating settlement accounts (`USD,EUR,INR,GBP`) at startup.
- **Docker build Maven 429 rate limits:** `./mvnw` downloading Maven zip hit HTTP 429 in CI. Fixed by building with `maven:3.9-eclipse-temurin-21-alpine` and calling `mvn -B` directly, plus BuildKit cache mount for `/root/.m2` and a retry loop on `dependency:go-offline`. CI jobs also call `mvn -B` directly.
- **Trivy CVE upgrades & Alpine cache staleness:** Upgraded Spring Boot to `3.5.16`, PostgreSQL driver to `42.7.12`, Tomcat to `10.1.63`, Netty to `4.1.142.Final`, Jackson to `2.21.10`, and `react-router` to `7.18.8`. Added daily `APK_CACHE_BUST` (`date -u +%F`) in `Dockerfile` and `.github/workflows/ci.yml` so GHA layer cache cannot keep stale Alpine packages.
- **Ignored CVEs in `.trivyignore`:**
  - `CVE-2026-47884` and `CVE-2026-47890` (`spring-webmvc` `6.2.19`): no OSS fix on `6.2.x` (`7.0.9+` requires Spring Boot `4.x`). Review date: `2027-06-30`.
  - `CVE-2026-59414` (`spring-boot` `3.5.16`, `EndpointRequest`/`PathRequest` trailing-slash bypass): not used (`SecurityConfig` uses explicit string matchers). Review date: `2027-01-31`.
  - `CVE-2026-59313` (`spring-webmvc` `6.2.19`, functional SSE CRLF injection): no `RouterFunction`/`ServerResponse.sse`/`SseEmitter`/`text/event-stream` usage. Review date: `2027-06-30`.
  - `CVE-2026-47889` (`spring-web` `6.2.19`, WebFlux/Jetty 12 `SameSite` cookie bug): Spring MVC on Tomcat only, zero WebFlux/Jetty dependencies. Review date: `2027-06-30`.
  - `CVE-2026-59282` (`spring-beans` `6.2.19`, `DataBinder` unbounded self-populating `List` growth): `@RequestBody` JSON records only, zero `DataBinder`/`@ModelAttribute`/collection DTO fields. Review date: `2027-06-30`.
  - `CVE-2026-142242` (`jjwt-impl` `0.12.6`, JWE unbounded decompression DoS): affects through `0.13.0` (latest release, no fixed version yet). We only issue/accept signed JWS tokens and pre-reject non-3-segment, `"zip"`, and `"enc"` tokens in `JwtTokenProvider` before calling JJWT. Review date: `2027-03-31`.
- **Remaining `npm audit` items (not yet upgraded):** `zod < 4.6.6` (`3.25.76` installed, high) and dev-only `vitest` / `tinypool` (`2.1.8` installed, critical).
- **Local `trivy` timeout:** First Docker Trivy run needs `--timeout 15m` and a persistent `trivy-cache` volume while downloading `trivy-db` and `trivy-java-db`.

## Gotchas

- **Render free-tier cold starts:** The backend sleeps when idle; first request can take up to ~60 seconds. The frontend shows `ColdStartBanner` after 3 seconds.
- **Monitor `/actuator/health`, not `/`:** The root URL has no public landing handler; health checks must target `/actuator/health`.
- **CORS allow-list:** Backend `CORS_ALLOWED_ORIGINS` must exactly match the deployed frontend origin (no trailing slash, no `*` wildcard), or even public endpoints like `/api/v1/auth/register` return `403`.
- **`vercel.json` is static:** It cannot read env vars. Replace `https://YOUR-BACKEND.onrender.com` in `frontend/vercel.json` (`connect-src`) if the Render backend URL ever changes.
- **Re-running prettier after config edits:** CI `frontend-ci` runs `npm run format:check`, which includes `frontend/vercel.json`.
- **`prod` profile validation:** Fails startup if `JWT_SECRET` is under 32 bytes or equals the placeholder in `.env.example`, if `ADMIN_PASSWORD` is weak, or if `loadtest` is also active.
- **Running locally:**
  - Backend stack: `docker compose up --build` (set `SPRING_PROFILES_ACTIVE=dev` and `CORS_ALLOWED_ORIGINS=http://localhost:5173` in untracked `.env`).
  - Frontend dev: `cd frontend && npm install && npm run dev` (proxies `/api` and `/actuator` to `http://localhost:8080`).
  - Backend tests: `./mvnw test` (unit only) or `./mvnw verify` (Testcontainers + `80%` JaCoCo gate).
  - Frontend checks: `cd frontend && npm run format:check && npm run lint && npm test && npm run build`.
  - Load test: `docker compose -f docker-compose.yml -f docker-compose.loadtest.yml up --build -d`, then `.\jmeter\run-load-test.ps1` (requires Java 21).
  - E2E smoke test: `cd frontend && npm run test:e2e` (needs live backend + `E2E_ADMIN_EMAIL` / `E2E_ADMIN_PASSWORD` env vars).

## How to Update This File

Append a short dated bullet under **Known Issues & Past Fixes**, **Decisions Already Made**, or **Gotchas** after each major change, migration, CVE upgrade, or hosting change. Keep it factual and never write secret values here.
