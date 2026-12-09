# LedgerLock JMeter Load Testing Guide & Results

## 1. Recorded Full-Suite Benchmark (`report-20261209-151322`)

Executed via:

```powershell
.\jmeter\run-load-test.ps1 -JMeterBin "C:\tools\apache-jmeter-5.6.3\bin\jmeter.bat"
```

Default workload parameters (`serialize_threadgroups = true`, 30 seconds per scenario):
- **Setup**: `50` customer accounts registered, logged in, created, and funded with `100,000.00 USD` (`201` setup requests total including Admin login)
- **Scenario A (`Hot Pair`)**: `100` threads transferring `1.00` back and forth between the same 2 accounts
- **Scenario B (`Spread`)**: `200` threads executing random `1.00` transfers across `50` accounts
- **Scenario C (`Retry Storm`)**: `100` threads sending each `10.00` deposit twice consecutively with the same `Idempotency-Key` (`C1` original + `C2` duplicate replay verifying `Idempotent-Replayed: true`)
- **Scenario D (`Mixed`)**: `100` threads randomly switching across transfers, deposits, withdrawals, and cached balance reads
- **Teardown**: Admin `POST /api/v1/admin/reconciliation/run` + direct PostgreSQL SQL conservation check

---

## 2. Machine, Docker & Environment Specs

| Component | Exact Measured Spec |
|---|---|
| Host CPU | `Intel(R) Core(TM) i5-1035G1 CPU @ 1.00GHz` (`4` cores / `8` logical processors) |
| Host RAM | `7.74 GiB` (`8,314,421,248` bytes) |
| Host OS | `Microsoft Windows 11 Home Single Language` (`10.0.26300`, `64-bit`) |
| Docker Desktop Engine | `29.10.1`, allocated `8` CPUs and `3.76 GiB` (`3,854.77 MiB` / `4,042,022,912` bytes) total memory |
| `app` Container (`docker-compose.loadtest.yml`) | `2.0` CPUs, `1536M` memory limit (`SPRING_PROFILES_ACTIVE=loadtest`, `DB_POOL_MAX_SIZE=40`, `DB_POOL_MIN_IDLE=10`, `-XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0`) |
| `postgres` Container (`docker-compose.loadtest.yml`) | `2.0` CPUs, `1G` memory limit (`postgres:16-alpine`, `max_connections=250`, `shared_buffers=256MB`) |
| `redis` Container (`docker-compose.loadtest.yml`) | `1.0` CPU, `512M` memory limit (`redis:7-alpine`) |
| JMeter / JVM Runtime | Apache JMeter `5.6.3` on Eclipse Temurin Java `21.0.10` |

> [!NOTE]
> **Single-Laptop Co-Location Caveat:** JMeter (`100`–`200` concurrent client threads) and all three Docker containers (`app`, `postgres`, `redis`) ran on the exact same 4-core / 7.74 GiB laptop (`3.76 GiB` Docker VM RAM cap). Host CPU scheduling, Windows/Docker virtualization overhead, and JMeter client GC contend directly with the server, so these throughput and latency numbers are conservative relative to a dedicated multi-host deployment.

---

## 3. Overall Summary & Post-Run Verification

- **Console Summary (`run-load-test.ps1` / JMeter Summariser)**:
  - `totalSamples=13793`
  - `errorRate=0.00%` (`0` errors)
  - Overall live summariser throughput: `95.9 req/s` (`96.10` req/s exact in `statistics.json`: `96.10708139105472`)
  - Latency: `avg 1033 ms` (`1033.58 ms` in JSON), `min 6 ms`, `p50 652 ms`, `p95 3497.59 ms`, `p99 8634.17 ms`, `max 20457 ms`
  - `setupSamples=201` (`0` errors)
- **Teardown Reconciliation (`POST /api/v1/admin/reconciliation/run`)**:
  - `status=OK` (`200 OK`, `890 ms`)
  - `accountsChecked=155`, `mismatchedAccounts=0`, `unbalancedTransactions=0`, `globalBalanced=true`
  - `currencyTotals={EUR: 0.0000, GBP: 0.0000, USD: 0.0000, INR: 0.0000}`
  - Tracked expected contention codes: `HTTP_409=0`, `HTTP_422=0`
- **SQL Conservation Check**: **PASSED** (`0` currencies with non-zero account sum across `accounts`)
- **Archived Raw JSON Summary**: [`docs/loadtest-statistics-20261209-151322.json`](loadtest-statistics-20261209-151322.json) (JMeter HTML dashboards in `jmeter/report-*` and `.jtl` files are gitignored).

---

## 4. Per-Scenario Results (`statistics.json`)

| Label / Scenario | Threads | Samples | Errors | Error % | Throughput (req/s) | Avg (ms) | p50 (ms) | p95 (ms) | p99 (ms) | Min (ms) | Max (ms) |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| **Setup - Admin Login** | 1 | 1 | 0 | 0.0% | 0.94 | 1063.00 | 1063.0 | 1063.00 | 1063.00 | 1063 | 1063 |
| **Setup - Register Customer** | 1 | 50 | 0 | 0.0% | 3.40 | 129.24 | 117.5 | 250.64 | 353.00 | 94 | 353 |
| **Setup - Login Customer** | 1 | 50 | 0 | 0.0% | 3.45 | 125.65 | 122.0 | 165.84 | 183.00 | 97 | 183 |
| **Setup - Create Wallet** | 1 | 50 | 0 | 0.0% | 3.49 | 12.22 | 9.5 | 28.14 | 109.00 | 6 | 109 |
| **Setup - Initial Deposit 100000** | 1 | 50 | 0 | 0.0% | 3.52 | 22.60 | 17.0 | 60.89 | 148.00 | 11 | 148 |
| **Scenario A: Hot Pair (`A <-> B`, 1.00)** | 100 | 2804 | 0 | 0.0% | 91.11 | 996.29 | 730.0 | 2525.50 | 6418.44 | 22 | 14086 |
| **Scenario B: Spread Transfer 1.00 (50 accts)** | 200 | 2172 | 0 | 0.0% | 66.72 | 2696.39 | 1706.0 | 8939.44 | 12820.83 | 22 | 20457 |
| **Scenario C1: Deposit Original** | 100 | 2317 | 0 | 0.0% | 75.11 | 857.73 | 805.0 | 1722.19 | 2231.28 | 25 | 2581 |
| **Scenario C2: Deposit Duplicate Replay** | 100 | 2241 | 0 | 0.0% | 73.57 | 361.37 | 362.0 | 571.90 | 779.37 | 9 | 1188 |
| **Scenario D0: Mixed Transfer** | 100 (shared) | 1015 | 0 | 0.0% | 33.09 | 660.30 | 511.0 | 1780.79 | 2797.56 | 19 | 4026 |
| **Scenario D1: Mixed Deposit** | 100 (shared) | 1072 | 0 | 0.0% | 34.85 | 865.93 | 715.0 | 2276.14 | 2751.25 | 21 | 3214 |
| **Scenario D2: Mixed Withdrawal** | 100 (shared) | 950 | 0 | 0.0% | 30.96 | 834.85 | 692.0 | 2212.49 | 2816.47 | 21 | 3695 |
| **Scenario D3: Mixed Balance Read** | 100 (shared) | 1020 | 0 | 0.0% | 33.53 | 392.91 | 339.0 | 900.74 | 1934.10 | 6 | 2127 |
| **Teardown - Run Reconciliation** | 1 | 1 | 0 | 0.0% | 1.12 | 890.00 | 890.0 | 890.00 | 890.00 | 890 | 890 |
| **Total (Entire Run)** | — | **13793** | **0** | **0.0%** | **96.10** *(95.9 summariser)* | **1033.58** *(1033 summariser)* | **652.0** | **3497.59** | **8634.17** | **6** | **20457** |

---

## 5. Bottleneck & Latency Behavior Analysis

- **Why latency spikes at 200 concurrent threads (`Scenario B`, `p95=8939.44 ms`, `p99=12820.83 ms`, `max=20457 ms`)**:
  - `Scenario B` (transfers only across `50` accounts at `200` threads) was slower than `Scenario A` (hot pair at `100` threads), showing the bottleneck at `200` concurrency came from **HikariCP connection queuing (`DB_POOL_MAX_SIZE=40`, leaving up to `160` threads waiting for a DB connection)** and **CPU throttling under the `app` container's `2.0`-CPU limit** (`docker-compose.loadtest.yml`), rather than row-lock contention.
- **Hot-pair contention at 100 threads (`Scenario A`)**:
  - Hot-pair locking alone did not dominate latency at `100` threads (`Scenario A` sustained `91.11` req/s with `p50=730.0 ms`, faster than `Scenario B`'s `66.72` req/s at `200` threads).
- **System settlement serialization on deposits and withdrawals (`C1`, `D1`, `D2`)**:
  - Every `POST /deposits` and `POST /withdrawals` operation in `C1`, `D1`, and `D2` locks the shared `SYSTEM_SETTLEMENT_USD` row alongside the customer wallet, serializing concurrent deposits and withdrawals on that single settlement row (`p50=805.0 ms` on `C1`, `715.0 ms` on `D1`, `692.0 ms` on `D2`).
  - By contrast, duplicate retries served from Redis (`C2`, `p50=362.0 ms`, `p99=779.37 ms`) and cached balance reads (`D3`, `p50=339.0 ms`) bypass PostgreSQL row locks completely.

---

## 6. How to Re-Run

1. **Start the load-test Compose stack:**
   ```bash
   docker compose -f docker-compose.yml -f docker-compose.loadtest.yml up --build -d
   ```
   > [!IMPORTANT]
   > `application-loadtest.properties` relaxes rate limits and account lockout thresholds strictly for load testing. `ProdSecurityValidator` prevents startup if `prod` and `loadtest` profiles are ever combined.
2. **Run JMeter non-GUI benchmark:**
   - **Windows (PowerShell, requires Java 21):**
     ```powershell
     .\jmeter\run-load-test.ps1 -JMeterBin "C:\tools\apache-jmeter-5.6.3\bin\jmeter.bat"
     ```
   - **Linux / macOS:**
     ```bash
     chmod +x jmeter/run-load-test.sh
     ./jmeter/run-load-test.sh
     ```
