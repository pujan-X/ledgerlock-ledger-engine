# LedgerLock JMeter Load Testing Guide & Results

> [!NOTE]
> The JMeter suite (`jmeter/ledger-load-test.jmx`) and Docker Compose load-test override (`docker-compose.loadtest.yml`) are ready to run. The benchmark table below intentionally uses `[PENDING_RUN]` placeholders until a live JMeter run is executed on your target machine (`jmeter` is not installed in this environment). Never fabricate benchmark measurements.

---

## 1. How to Run

1. **Start the stack with the dedicated `loadtest` profile:**
   ```bash
   docker compose -f docker-compose.yml -f docker-compose.loadtest.yml up --build -d
   ```
   Wait until `http://localhost:8080/actuator/health` reports `UP`.

   > [!IMPORTANT]
   > `application-loadtest.properties` raises per-IP, per-user, and login rate limits to `1,000,000/min` so the benchmark stresses PostgreSQL row locking and Redis idempotency instead of HTTP `429 RATE_LIMITED`. `ProdSecurityValidator` fails application startup if `prod` and `loadtest` are ever combined.

2. **Execute JMeter in non-GUI mode + HTML Dashboard + SQL Conservation Check:**
   - **Windows (PowerShell):**
     ```powershell
     .\jmeter\run-load-test.ps1 -DurationSeconds 60
     ```
   - **Linux / macOS:**
     ```bash
     chmod +x jmeter/run-load-test.sh
     DURATION_SECONDS=60 ./jmeter/run-load-test.sh
     ```

3. **Teardown Verification:**
   - The JMeter `tearDown` thread group calls `POST /api/v1/admin/reconciliation/run` and fails the test run if `status != "OK"`, `mismatchedAccounts != 0`, `unbalancedTransactions != 0`, or `globalBalanced != true`.
   - The runner script additionally executes a PostgreSQL SQL query asserting `SUM(cached_balance) = 0` per currency across all accounts.

---

## 2. Machine & Environment Specs

| Component | Spec (fill from benchmark host) |
|---|---|
| Host OS / CPU | `[PENDING_RUN]` |
| Docker Desktop / Container Limits (`docker-compose.loadtest.yml`) | App: 2 vCPU / 1536 MiB (`DB_POOL_MAX_SIZE=40`, `DB_POOL_MIN_IDLE=10`); Postgres 16: 2 vCPU / 1 GiB (`max_connections=250`); Redis 7: 1 vCPU / 512 MiB |
| JVM / Spring Profile | Eclipse Temurin JRE 21 (`-XX:MaxRAMPercentage=75.0`), `SPRING_PROFILES_ACTIVE=loadtest` |
| JMeter Version | `[PENDING_RUN]` (authored for Apache JMeter 5.6.3) |

---

## 3. Measured Benchmark Results

| Scenario | Concurrency | Throughput (req/s) | p50 (ms) | p95 (ms) | p99 (ms) | Real Error Rate | 409 / 422 Expected Contention | Post-Run Reconciliation & SQL Check |
|---|---:|---:|---:|---:|---:|---:|---:|---|
| **A: Hot Pair (`A <-> B`, 1.00)** | 100 threads | `[PENDING_RUN]` | `[PENDING_RUN]` | `[PENDING_RUN]` | `[PENDING_RUN]` | `[PENDING_RUN]` | `[PENDING_RUN]` | `[PENDING_RUN]` |
| **B: Spread (50 accounts)** | 200 threads | `[PENDING_RUN]` | `[PENDING_RUN]` | `[PENDING_RUN]` | `[PENDING_RUN]` | `[PENDING_RUN]` | `[PENDING_RUN]` | `[PENDING_RUN]` |
| **C: Retry Storm (2x same `Idempotency-Key`)** | 100 threads | `[PENDING_RUN]` | `[PENDING_RUN]` | `[PENDING_RUN]` | `[PENDING_RUN]` | `[PENDING_RUN]` | `[PENDING_RUN]` | `[PENDING_RUN]` |
| **D: Mixed (Transfer / Deposit / Withdraw / Balance)** | 100 threads | `[PENDING_RUN]` | `[PENDING_RUN]` | `[PENDING_RUN]` | `[PENDING_RUN]` | `[PENDING_RUN]` | `[PENDING_RUN]` | `[PENDING_RUN]` |
