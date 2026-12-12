# Deploying LedgerLock to Render (Docker + Managed PostgreSQL & Redis)

This guide walks through deploying LedgerLock in production (`SPRING_PROFILES_ACTIVE=prod`) using the root [`Dockerfile`](../Dockerfile) as a Render Web Service backed by managed PostgreSQL 16 (Render PostgreSQL or Aiven) and a managed Redis-compatible store.

---

## 1. Provision Backing Data Stores

### A. PostgreSQL 16 (Render PostgreSQL or Aiven)
1. Create a PostgreSQL 16 database named `ledgerlock` with a dedicated non-superuser application role.
2. Copy the internal/external connection parameters and format a JDBC URL with SSL enforced (`sslmode=require` for external/Aiven endpoints, or internal Render network TLS as provided):
   ```text
   DB_URL=jdbc:postgresql://<DB_HOST>:<DB_PORT>/ledgerlock?sslmode=require
   ```
3. Note Flyway automatically applies `V1`–`V6` migrations cleanly on startup (`spring.flyway.enabled=true`, `spring.jpa.hibernate.ddl-auto=validate`).

### B. Managed Redis 7 (Render Key Value / Upstash / Aiven Redis)
1. Provision a Redis-compatible instance.
2. Record `REDIS_HOST`, `REDIS_PORT`, and `REDIS_PASSWORD` (if authentication is enabled).
   > [!NOTE]
   > If your managed Redis provider mandates `rediss://` (TLS), ensure Spring Boot Redis SSL is enabled (`SPRING_DATA_REDIS_SSL_ENABLED=true`) if connecting over public TLS ports.

---

## 2. Generate Strong Secrets

`ProdSecurityValidator` fails startup in `prod` if `JWT_SECRET` is shorter than 32 bytes, matches `.env.example`'s placeholder, or if `ADMIN_PASSWORD` is shorter than 12 characters / matches common values.

### Linux / macOS (`openssl`)
```bash
# Minimum 256-bit (64-char base64 random JWT signing secret)
openssl rand -base64 48

# Strong random initial ADMIN password
openssl rand -base64 24
```

### Windows PowerShell
```powershell
# Random 48-byte Base64 JWT_SECRET
[Convert]::ToBase64String((1..48 | ForEach-Object { [byte][System.Security.Cryptography.RandomNumberGenerator]::GetInt32(0, 256) }))

# Random 24-byte Base64 ADMIN_PASSWORD
[Convert]::ToBase64String((1..24 | ForEach-Object { [byte][System.Security.Cryptography.RandomNumberGenerator]::GetInt32(0, 256) }))
```

---

## 3. Configure Render Web Service

1. In the Render dashboard, select **New +** -> **Web Service** and connect your Git repository.
2. Choose **Docker** as the Runtime/Language (`Dockerfile` at repository root).
3. Configure **Health Check Path**:
   ```text
   /actuator/health
   ```
4. Configure all **Environment Variables**:

| Variable | Required in `prod` | Example / Recommended Production Value | Purpose |
|---|---|---|---|
| `SPRING_PROFILES_ACTIVE` | **Yes** | `prod` | Disables Swagger UI by default, hides health details, enforces strict `ProdSecurityValidator` checks |
| `PORT` | Render sets automatically | `8080` | HTTP server port (`server.port=${PORT:8080}`) |
| `DB_URL` | **Yes** | `jdbc:postgresql://<host>:<port>/ledgerlock?sslmode=require` | PostgreSQL JDBC URL |
| `DB_USERNAME` | **Yes** | `ledgerlock` | PostgreSQL user |
| `DB_PASSWORD` | **Yes** | `<managed-db-password>` | PostgreSQL password |
| `DB_POOL_MAX_SIZE` | Recommended | `10` (free tier) / `20` (paid) | Hikari max pool size (`<` DB `max_connections`) |
| `DB_POOL_MIN_IDLE` | Recommended | `2` (free tier) / `5` (paid) | Hikari minimum idle connections |
| `REDIS_HOST` | **Yes** | `<redis-host>` | Managed Redis host |
| `REDIS_PORT` | **Yes** | `6379` | Managed Redis port |
| `REDIS_PASSWORD` | If auth required | `<redis-password>` | Managed Redis password |
| `JWT_SECRET` | **Yes** | `<generated 32+ byte secret>` | HMAC-SHA256 signing key (no committed default) |
| `JWT_ACCESS_EXPIRATION_MS` | Optional | `900000` | 15-minute access token TTL |
| `JWT_REFRESH_EXPIRATION_MS` | Optional | `604800000` | 7-day refresh session TTL |
| `ADMIN_EMAIL` | **Yes** (initial boot) | `admin@yourdomain.com` | Seeded initial `ADMIN` email |
| `ADMIN_PASSWORD` | **Yes** (initial boot) | `<generated 16+ char password>` | Seeded initial `ADMIN` password |
| `ADMIN_FULL_NAME` | Optional | `LedgerLock Administrator` | Seeded `ADMIN` display name |
| `SWAGGER_ENABLED` | Recommended | `false` | Keeps `/swagger-ui/**` and `/v3/api-docs/**` off in `prod` |
| `CORS_ALLOWED_ORIGINS` | **Yes** | `https://app.yourdomain.com` | Explicit origin allow-list (wildcards `*` fail startup) |
| `FORWARD_HEADERS_STRATEGY` | **Yes (Render proxy)** | `native` | Enables Tomcat `RemoteIpValve` so `request.getRemoteAddr()` resolves client IP from `X-Forwarded-For` safely |
| `TRUSTED_PROXY_REGEX` | Recommended | Default private CIDR + loopback regex | Restricts trusted proxy hops so clients cannot spoof `X-Forwarded-For` |
| `SETTLEMENT_BOOTSTRAP_CURRENCIES` | Optional | `USD,EUR,INR,GBP` | Pre-provisioned system settlement accounts at boot |
| `IDEMPOTENCY_TTL_HOURS` | Optional | `24` | Redis `COMPLETED` idempotency cache TTL |
| `RECONCILIATION_ENABLED` | Optional | `true` | Enables hourly scheduled snapshot reconciliation |
| `RECONCILIATION_CRON` | Optional | `0 0 * * * *` | Cron expression (`@Scheduled`) for reconciliation |
| `RATE_LIMIT_LOGIN_IP_PER_MIN` | Optional | `5` | Login IP rate limit |
| `RATE_LIMIT_LOGIN_EMAIL_PER_MIN` | Optional | `5` | Login email rate limit |
| `RATE_LIMIT_MONEY_MOVEMENT_PER_MIN` | Optional | `30` | Authenticated money movement rate limit per user |
| `RATE_LIMIT_API_IP_PER_MIN` | Optional | `120` | General API traffic rate limit per IP |
| `MAX_FAILED_LOGIN_ATTEMPTS` | Optional | `5` | Failures before temporary lockout |
| `LOGIN_LOCKOUT_MINUTES` | Optional | `15` | Lockout duration |

---

## 4. Free-Tier Operational Caveats

> [!WARNING]
> Provider free-tier allowances, expiration policies, and idle behaviors change over time. Always review **Render's** and your **PostgreSQL/Redis provider's current free-tier terms and quotas** before deploying or trusting them for persistent data.

- **Cold starts / spin-down**: Free-tier web instances typically sleep after ~15 minutes of inactivity. The first request after idle triggers JVM startup + Flyway schema validation, causing a multi-second cold start (and potentially failing external webhooks with tight timeouts).
- **Database expiration**: Free Render PostgreSQL instances historically expire after a fixed trial period unless upgraded; managed free tiers on Aiven/external providers also enforce strict storage caps.
- **Connection limits**: Free PostgreSQL plans often allow as few as `20`–`25` total connections (leaving little room for migrations, admin tools, and app pools). Set `DB_POOL_MAX_SIZE=8`–`10` (`DB_POOL_MIN_IDLE=2`) so HikariCP stays comfortably below your provider's connection ceiling.
- **Memory limits vs. JVM heap**: The Dockerfile configures `-XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0`. On a 512 MiB free-tier container, 75% (`~384 MiB`) leaves ~128 MiB for JVM metaspace, thread stacks, Netty/Lettuce direct buffers, and OS overhead — keep thread counts and Hikari pool size modest (`DB_POOL_MAX_SIZE<=10`) to avoid container OOM kills.

---

## 5. Post-Deploy Verification Checklist

Replace `APP_URL`, `ADMIN_EMAIL`, and `ADMIN_PASSWORD` and verify every stage end-to-end:

1. **Health Check (`200 {"status":"UP"}`)**:
   ```bash
   curl -fsS https://<APP_URL>/actuator/health
   ```
   Confirm `/actuator/metrics` returns `401` when unauthenticated and `/swagger-ui.html` is disabled (`404`/`401` under `SWAGGER_ENABLED=false`).

2. **Login as Seeded Admin & Register/Login Test Customer**:
   ```bash
   ADMIN_TOKEN=$(curl -fsS -X POST https://<APP_URL>/api/v1/auth/login \
     -H "Content-Type: application/json" \
     -d '{"email":"<ADMIN_EMAIL>","password":"<ADMIN_PASSWORD>"}' | jq -r .accessToken)
   ```
   Register a customer (`POST /api/v1/auth/register` -> `202`), log in (`POST /api/v1/auth/login` -> `200`), and capture `CUST_TOKEN`.

3. **Create Two Accounts (`POST /api/v1/accounts` -> `201`)**:
   Create wallets `ACCT_A` and `ACCT_B` (`type: "CUSTOMER_WALLET"`, `currency: "USD"`).

4. **Fund `ACCT_A` via Deposit (`POST /api/v1/deposits` -> `201`)**:
   Pass `"Idempotency-Key: deploy-dep-001"` and `"amount": 100.00`. Confirm `ACCT_A` cached & computed balances equal `100.0000`.

5. **Execute Transfer (`POST /api/v1/transfers` -> `201`)**:
   Transfer `"amount": 25.50` from `ACCT_A` to `ACCT_B` with `"Idempotency-Key: deploy-tr-001"`. Save the returned transaction ID (`TX_ID`).

6. **Verify Idempotent Replay (`200 OK` + `Idempotent-Replayed: true`)**:
   Re-send the exact same `POST /api/v1/transfers` body and `"Idempotency-Key: deploy-tr-001"`. Confirm HTTP `200`, header `Idempotent-Replayed: true`, same `TX_ID`, and unchanged balances (`74.5000` / `25.5000`).

7. **Trigger Reconciliation as Admin (`POST /api/v1/admin/reconciliation/run` -> `200`)**:
   ```bash
   curl -fsS -X POST https://<APP_URL>/api/v1/admin/reconciliation/run \
     -H "Authorization: Bearer $ADMIN_TOKEN"
   ```
   Confirm `status == "OK"`, `mismatchedAccounts == 0`, `unbalancedTransactions == 0`, `globalBalanced == true`, and all `currencyTotals` equal `0.0000`.
