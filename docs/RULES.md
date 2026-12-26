# LedgerLock Rules & Conventions

Purpose: Lists the hard invariants, coding conventions, testing gates, security rules, and git workflow that contributors and AI assistants must follow.
Last updated: 2026-12-26

## Hard Invariants (Never Break)

1. **`ledger_entries` and `audit_log` are append-only.** Never update or delete rows in these tables. Fix mistakes by posting a compensating `REVERSAL` transaction.
2. **Every transaction balances.** `SUM(DEBIT) == SUM(CREDIT)` with at least `2` entries per transaction. Check this in service code before commit; PostgreSQL's deferred trigger backs it up.
3. **Never use floats for money.** Use `NUMERIC(19, 4)` in PostgreSQL, `BigDecimal` in Java, and decimal strings / scale-4 `BigInt` helpers (`frontend/src/lib/money.ts`) in TypeScript.
4. **Always lock accounts in canonical ascending UUID string order.** Sort with `UUID::toString` (not Java's signed `UUID.compareTo`) and lock in one `ORDER BY id ASC ... FOR UPDATE` query.
5. **Validate account state and balance only after locks are held.** Never check funds before acquiring `PESSIMISTIC_WRITE`.
6. **Every money-movement endpoint requires an `Idempotency-Key` header.** Applies to `POST /deposits`, `POST /withdrawals`, `POST /transfers`, and `POST /transactions/{id}/reverse`. Key format: `^[A-Za-z0-9_-]{3,64}$`.
7. **Never edit an existing Flyway migration.** Migrations `V1` through `V6` are immutable. Any schema change must be a new numbered file (`V7__...sql`, etc.).
8. **Never use `REQUIRES_NEW` inside a locked ledger operation for helper lookups/inserts.** A nested connection borrow can exhaust HikariCP and deadlock under concurrency.
9. **Reconciliation never auto-fixes data.** It runs in a `READ ONLY` + `REPEATABLE READ` snapshot and only reports drift.
10. **Never weaken tests or lower security/coverage gates.** Do not lower the `80%` JaCoCo threshold or Trivy `CRITICAL,HIGH` threshold to force CI green.

## Code Style & Repository Conventions

### Backend (Java 21 / Spring Boot)
- Keep layers separated under `com.ledgerlock`: `controller` -> `service` -> `repository` -> `domain`.
- Use DTOs (`dto/request`, `dto/response`) and mappers (`mapper`); never expose JPA entities directly from controllers.
- Return RFC 7807 `application/problem+json` errors from `GlobalExceptionHandler` with stable `code` and `requestId` fields. Never expose stack traces or raw SQL.
- Enforce pagination limits via `PaginationUtils` (max page size `100`, allow-listed sort fields).
- Map all DB column changes with `spring.jpa.hibernate.ddl-auto=validate` passing cleanly.

### Frontend (React 18 / TypeScript Strict)
- Formatting is enforced by Prettier (`npm run format:check`). Run `npm run format` after editing files, including JSON configs like `frontend/vercel.json`.
- ESLint uses `typescript-eslint` strict type-checked rules (`npm run lint`). No `any`, no non-null assertions (`!`), handle returned promises (`void navigate(...)` for React Router v7).
- Generate API types from OpenAPI (`npm run generate:api` or `npm run generate:api:local`). Do not guess API payload fields.
- Keep components feature-grouped under `frontend/src/features/` and shared primitives in `frontend/src/components/ui/`.
- Use `react-router` (v7), not `react-router-dom`.
- Never use `dangerouslySetInnerHTML`. Treat API strings as untrusted text.

## Testing Rules

- **New backend business logic** needs fast JUnit unit tests (`*Test.java`, run by `./mvnw test`).
- **New database, trigger, migration, security, or concurrency logic** needs Testcontainers integration tests (`*IT.java`, run by `./mvnw verify`).
- **Keep the 80% JaCoCo line-coverage gate** on `com.ledgerlock.service`, `com.ledgerlock.security`, and `com.ledgerlock.domain.*`.
- **Concurrency tests** must use a `CountDownLatch` start gate, a hard timeout, and collect thread exceptions instead of swallowing them.
- **New frontend forms, hooks, or UI flows** need Vitest + React Testing Library tests (`npm test`). Keep `npm run build` (`tsc -b && vite build`) green.
- **Dependency or routing upgrades** should run `npm run test:e2e` against a running backend when Docker is available.

## Security Rules

- **No secrets in git.** Never commit `.env`, passwords, JWT secrets, or connection strings. Reference config only by variable name in docs.
- **No logging of sensitive data.** Never log passwords, tokens, `Authorization` headers, or full request bodies. Use `LogMasker` for emails and account IDs.
- **Validate every input.** Enforce Jakarta Bean Validation (`@Valid`) and string length limits on backend DTOs, ISO 4217 currency checks, and Zod schemas on the frontend.
- **Enforce ownership on every route.** Customers may only access their own accounts (`403`, not `404`). Customers may only create `CUSTOMER_WALLET` accounts and cannot transact directly on `SYSTEM_SETTLEMENT_*` accounts.
- **Document any `.trivyignore` exception.** Prefer upgrading dependencies. If no patched OSS version exists, add the CVE to `.trivyignore` with justification and a review date in `SECURITY.md`.
- **Never combine `prod` and `loadtest` profiles.** `ProdSecurityValidator` must keep failing startup if both are active.

## Git & CI Rules

- Keep commits small, focused, and easy to review.
- Use conventional commit messages (for example `feat:`, `fix:`, `docs:`, `chore:`, `test:`).
- Do not bypass CI checks. Wait for green builds across `build-and-unit-tests`, `integration-tests`, `docker-build`, `security-scan`, and `frontend-ci` before merging.
- Dependabot updates stay on major-version guards configured in `.github/dependabot.yml` (Spring Boot `3.x`, Spring `6.x`, springdoc `2.x`, Testcontainers `1.x`, Java `21`). Merge Dependabot PRs one at a time after CI passes.
