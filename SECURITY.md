# LedgerLock Security Architecture & Threat Model

## 1. Threat Model

### Protected Assets
- **Double-entry ledger integrity**: `ledger_entries` history and `accounts.cached_balance` accuracy.
- **Customer & system funds**: preventing unauthorized withdrawals/transfers, negative balances, and double spending.
- **Authentication & session material**: user credentials (`BCrypt` hashes), JWT signing secret (`HMAC-SHA256`), and refresh token families.
- **Audit trail**: immutable forensic log of account creation, money movements, reversals, auth events, and reconciliation runs.

### Trust Boundaries
1. **Unauthenticated Internet -> API Edge**: untrusted HTTP inputs, headers (`X-Request-ID`, `Idempotency-Key`), and credentials.
2. **Authenticated Customer -> Ledger Engine**: untrusted account IDs (`IDOR` / cross-tenant tampering), concurrent retries, and parameter manipulation.
3. **Application -> PostgreSQL / Redis**: Redis is an accelerator and distributed lock/cache; PostgreSQL is the authoritative source of truth.

---

## 2. Implemented Protections

| Threat | Mitigation |
| :--- | :--- |
| **SQL Injection** | Spring Data JPA / parameterized JPQL & native queries (`:param` bindings); zero string-concatenated SQL. |
| **IDOR / Cross-Account Access** | Every account, balance, statement, transfer, deposit, withdrawal, and transaction query enforces `ownerId == caller.userId` (or `ADMIN`). Unauthorized access returns `403 Forbidden` (not `404`). Customers cannot create non-wallet accounts (`ASSET`, `EQUITY`, etc.) or transact directly on system settlement accounts. |
| **Privilege Escalation** | Self-registration (`POST /api/v1/auth/register`) ignores any role field and always assigns `CUSTOMER`. The first `ADMIN` is seeded only from environment variables (`ADMIN_EMAIL`, `ADMIN_PASSWORD`). Admin endpoints (`/api/v1/admin/**`, `/actuator/**` except health) require `ROLE_ADMIN`. |
| **Replay & Duplicate Charges** | `Idempotency-Key` validated (`^[A-Za-z0-9_-]{3,64}$`), scoped per `(initiated_by, idempotency_key)` in PostgreSQL and `idem:{userId}:{key}` in Redis with SHA-256 request payload fingerprinting (`422` on payload mismatch, `200` replay on identical retry). |
| **Double Spend & Deadlocks** | `PESSIMISTIC_WRITE` (`SELECT ... FOR UPDATE`) acquired on affected accounts in a single `ORDER BY id ASC` query inside one `@Transactional` boundary, followed by post-lock validation (`ACTIVE` status, currency match, sufficient funds). |
| **History Tampering** | `ledger_entries` and `audit_log` are marked `@Immutable` in JPA and protected by PostgreSQL `BEFORE UPDATE OR DELETE` triggers. Corrections are posted strictly as compensating `REVERSAL` transactions. `verify_transaction_balanced` deferred constraint trigger enforces `sum(debits) == sum(credits)` at commit. |
| **Brute Force & Enumeration** | Bucket4j rate limiting (Redis-backed with fail-safe local in-memory fallback) on login by IP & email (`5/min`), money movement per user (`30/min`), and general API per IP (`120/min`). Temporary 15-minute account lockout after 5 failed logins (logged to `audit_log`). Unknown email, wrong password, and locked accounts execute dummy BCrypt verification and return identical `401` responses. Registration returns `202 Accepted` generically without revealing existing emails. |
| **Weak Credentials & Secrets** | Passwords require >= 12 chars, reject bundled common passwords, and reject email/username substrings. `JWT_SECRET` has no default in config and must be >= 256 bits. `prod` profile rejects weak `ADMIN_PASSWORD` and disables Swagger by default. |
| **HTTP & Parser Attacks** | HSTS (`max-age=31536000; includeSubDomains`), `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, strict CSP (`default-src 'none'`), `Referrer-Policy: no-referrer`, `Cache-Control: no-store`. Explicit CORS allow-list (wildcards rejected at startup, credentials off). Request body capped at 64 KB and JSON nesting depth capped at 32. Page sizes capped at 100 and sort properties validated against an allow-list. |
| **Log Data Leakage** | Passwords, tokens, Authorization headers, and full request bodies are never logged. Emails (`a***@domain.com`) and account IDs are masked in application logs. |

---

## 3. Known Limitations

- **No Multi-Factor Authentication (MFA)**: Authentication relies on email/password + JWT; high-value actions do not yet require TOTP/WebAuthn step-up verification.
- **Static HMAC JWT Secret**: Tokens are signed using a symmetric HMAC-SHA256 secret from `JWT_SECRET` rather than KMS/HSM-backed asymmetric keys with automated key rotation.
- **Access Token Revocation Window**: Access tokens are stateless JWTs valid until their 15-minute expiration. `POST /api/v1/auth/logout` and refresh-token reuse detection revoke the refresh session immediately, preventing new access tokens from being minted, but an already-issued access token remains valid for up to 15 minutes.
- **No Edge WAF / DDoS Mitigation**: Application-level Bucket4j rate limiting protects the service process, assuming an upstream reverse proxy / CDN / WAF (e.g., Cloudflare or Render edge) handles volumetric L3/L4/L7 floods and TLS termination.
- **Account Lockout DoS Abuse**: Repeated-failure protection locks an account for 15 minutes after 5 failed login attempts. An attacker who knows a victim's email address can deliberately submit wrong passwords to temporarily lock the victim out—the standard trade-off of password lockouts. Per-IP rate limiting bounds brute-force spray volume, and lockouts expire automatically after 15 minutes.
- **Non-Enumerating Registration UX Trade-Off**: `POST /api/v1/auth/register` always returns `202 Accepted` regardless of whether the email already exists so callers cannot enumerate registered accounts. Because a real user cannot immediately tell from the HTTP response whether signup succeeded or collided with an existing account, a production deployment should pair this with out-of-band email verification.
- **Trusted Proxy IP Assumption**: Rate limiting inspects `request.getRemoteAddr()`, with `server.forward-headers-strategy=native` and `server.tomcat.remoteip.internal-proxies` (`TRUSTED_PROXY_REGEX`) configured so Tomcat's `RemoteIpValve` resolves `X-Forwarded-For` / `X-Forwarded-Proto` **only** when the immediate peer IP matches a trusted internal proxy CIDR (such as Render's reverse proxy). Spoofed `X-Forwarded-For` headers from untrusted clients are ignored.

---

## 4. Documented Trivy / Dependency Exceptions

All remediable CVEs are patched directly by upgrading dependencies (`pom.xml`) and Alpine runtime packages (`Dockerfile`). The following exceptions in [.trivyignore](.trivyignore) apply solely because no patched open-source version exists on the current dependency line (`spring-webmvc` `6.2.19` is the final OSS `6.2.x` release, and `jjwt-impl` is vulnerable through `0.13.0`, the latest release):

| CVE | Package | Severity | Exposure & Compensating Controls | Review Date |
| :--- | :--- | :--- | :--- | :--- |
| **CVE-2026-47884** | `org.springframework:spring-webmvc:6.2.19` | `CRITICAL` | Affects `XsltView` path handling under implicit view-name resolution (`/**` catch-all). LedgerLock exposes strictly JSON `@RestController` APIs, registers zero `XsltView` or XSLT/HTML view resolvers, and protects all non-auth routes with Spring Security. | `2027-06-30` (or Spring Boot `4.x` migration) |
| **CVE-2026-47890** | `org.springframework:spring-webmvc:6.2.19` | `CRITICAL` | Affects Server-Sent Event (SSE) view-fragment streaming (`SseEmitter` / `ResponseBodyEmitter`). LedgerLock uses neither `SseEmitter`, `ResponseBodyEmitter`, WebFlux, nor server-side HTML/view rendering. | `2027-06-30` (or Spring Boot `4.x` migration) |
| **CVE-2026-142242** | `io.jsonwebtoken:jjwt-impl:0.12.6` | `HIGH` | Unbounded decompression DoS when parsing JWE payloads (no fixed version exists; affects through `0.13.0`, the latest release). LedgerLock only creates and accepts signed JWS tokens (`signWith(signingKey)` / `Jwts.parser().verifyWith(signingKey).build().parseSignedClaims(token)`), never configures decryption keys, and never parses JWE. `JwtTokenProvider` also enforces a pre-parse guard rejecting tokens with more or fewer than 3 dot-separated segments, oversized headers (`> 1024` chars), or `"zip"` / `"enc"` header fields with `401 Unauthorized` before invoking JJWT. | `2027-03-31` |
| **CVE-2026-59414** | `org.springframework.boot:3.5.16` | `CRITICAL` | Authorization bypass via trailing-slash mismatch in `EndpointRequest` / `PathRequest` matchers (no OSS fix on `3.5.x`; fixed in `4.0.10`/`4.1.3`). LedgerLock has zero uses of `EndpointRequest` or `PathRequest`; `SecurityConfig` uses explicit string matchers (`"/actuator/health"`, `"/actuator/health/**"` public; `"/api/v1/admin/**"`, `"/actuator/**"` require `ROLE_ADMIN`). | `2027-01-31` |
| **CVE-2026-59313** | `org.springframework:spring-webmvc:6.2.19` | `CRITICAL` | CRLF injection / SSE stream corruption in Spring MVC functional `RouterFunction` / `ServerResponse.sse()` (no OSS fix on `6.2.x`; fixed in `7.0.9+`). LedgerLock has zero `RouterFunction`, `ServerResponse.sse`, `SseEmitter`, `ResponseBodyEmitter`, or `text/event-stream` usage. | `2027-06-30` (or Spring Boot `4.x` migration) |
| **CVE-2026-47889** | `org.springframework:spring-web:6.2.19` | `HIGH` | Dropped `SameSite` cookie attribute in Spring WebFlux on Jetty 12 Core (no OSS fix on `6.2.x`; fixed in `7.0.9+`). Maven dependency tree confirms Spring MVC on embedded Tomcat (`tomcat-embed-core:10.1.63`), zero `spring-webflux` or Jetty dependencies, and stateless Bearer JWT auth (no session cookies). | `2027-06-30` (or Spring Boot `4.x` migration) |
| **CVE-2026-59282** | `org.springframework:spring-beans:6.2.19` | `HIGH` | DoS via unbounded list growth in `DataBinder` nested property path evaluation (`https://spring.io/security/cve-2026-59282`; no OSS fix on `6.2.x`; fixed in `7.0.9+`). Exploitation requires `DataBinder` mapping onto a self-populating `List` whose elements expose sub-properties. LedgerLock has zero `@ModelAttribute`/`WebDataBinder`/`@InitBinder` usage; all endpoints bind JSON via `@Valid @RequestBody` onto immutable Java `record` DTOs with zero collection fields. | `2027-06-30` (or Spring Boot `4.x` migration) |
