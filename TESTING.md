# LedgerLock Verification & Testing Guide

## How to Run

- **Fast Unit Suite (Surefire, no Docker required):**
  ```bash
  ./mvnw test
  ```
  Executes all `*Test.java` unit tests (domain entities, JWT/security helpers, service logic with mocks).

- **Full Verification Suite (Unit + Testcontainers Integration + Concurrency + JaCoCo >= 80%):**
  ```bash
  ./mvnw verify
  ```
  Executes `*Test.java` via Maven Surefire, then starts one singleton PostgreSQL 16 and one singleton Redis 7 container per JVM (`AbstractIntegrationTest` / `AbstractPostgresOnlyIntegrationTest`) to run all `*IT.java` suites via Maven Failsafe, followed by `jacoco:report` and `jacoco:check` (minimum 80% line coverage on `com.ledgerlock.service`, `com.ledgerlock.security`, and `com.ledgerlock.domain.*`).

- **Optional 10x Concurrency Flakiness Check:**
  ```bash
  ./mvnw failsafe:integration-test failsafe:verify -Dit.test=ConcurrencySuiteIT -Dconcurrency.iterations=10
  ```

- **Notes on Execution Environment & Connection Pooling:**
  - Every request holds one Hikari connection while waiting on PostgreSQL row locks, so connection pool size directly caps effective DB write concurrency (`application-test.properties` sets `maximum-pool-size=8` to avoid exceeding Postgres limits across cached contexts, while `ConcurrencySuiteIT` raises it to `32`; `README.md` Engineering Decisions will capture this trade-off in Phase 7).
  - Target Java version is **Java 21** (`<java.version>21</java.version>` in `pom.xml`, `eclipse-temurin:21-*` in `Dockerfile`, and Phase 7 GitHub Actions CI will pin Java 21 + Maven dependency caching).

---

## Guarantees & Proving Tests

| Guarantee | Proving Tests |
|---|---|
| **Deadlock-free pessimistic lock ordering** (`UUID::toString` ascending order matching PostgreSQL `ORDER BY id ASC ... FOR UPDATE`) | `LedgerServiceTest.lockOrderIsAlwaysAscendingRegardlessOfFromAndTo`, `ConcurrencySuiteIT.opposingTransfers100ThreadsMultipleRoundsHaveZeroDeadlocksAndConserveMoney`, `LedgerConcurrencySmokeIT.fiftyThreadsRandomTransfersConserveMoneyWithZeroDeadlocks` |
| **Non-overdraft balance protection under concurrency** (50 threads withdrawing 10.00 from 100.00 -> 10 succeed, 40 `INSUFFICIENT_FUNDS`, final 0.00) | `ConcurrencySuiteIT.overdraftRace50ThreadsWithdraw10From100Balance`, `LedgerServiceTest.transferRejectsInsufficientFunds` |
| **Raw-SQL negative-balance guard** (`chk_accounts_no_negative_balance` rejects negative `cached_balance` when `allow_overdraft = false`) | `DatabaseInvariantsIT.checkConstraintBlocksNegativeBalanceOnNonOverdraftAccountViaRawSql` |
| **Money conservation & double-entry equality** (`sum(wallets) + sum(settlement) == 0`, `debits == credits`, `cached == computed`) | `ConcurrencySuiteIT.manyAccounts200ThreadsMixedDepositsWithdrawalsAndTransfersConserveAllInvariants`, `LedgerPropertyIT.seededRandomOperationSequencesAlwaysPreserveAllLedgerInvariants`, `LedgerIT.depositTransferWithdrawMaintainExactCachedAndComputedBalances` |
| **Deferred PostgreSQL double-entry trigger** (`trg_verify_transaction_balanced` rejects unbalanced entry sets at commit even on direct SQL) | `DatabaseInvariantsIT.deferredTriggerRejectsDirectSqlInsertOfUnbalancedEntriesAtCommit`, `SchemaMigrationIT.flywaySchemaAndTriggersEnforceImmutabilityAndDoubleEntry` |
| **Append-only immutability on `ledger_entries` & `audit_log`** (`trg_ledger_entries_immutable`, `trg_audit_log_immutable` block `UPDATE` and `DELETE`) | `DatabaseInvariantsIT.appendOnlyTriggersRejectUpdateAndDeleteOnLedgerEntriesAndAuditLog`, `ReconciliationAndObservabilityIT.appendOnlyTriggersRejectUpdateAndDeleteOnLedgerAndAuditLogs` |
| **Clean schema migration V1..latest & Hibernate validation parity** | `DatabaseInvariantsIT.flywayV1ThroughLatestAppliesCleanlyFromEmptyDatabaseAndPassesHibernateValidate` |
| **Race-safe settlement account creation & startup pre-provisioning** (`USD`/`EUR`/`INR`/`GBP` pre-created at startup; 50 concurrent first-ever `JPY` deposits yield 1 settlement row) | `AdminBootstrapInitializerTest`, `ConcurrencySuiteIT.firstEverDepositInBrandNewCurrency50ThreadsRaceCleanly` |
| **Per-user idempotency deduplication, failure cleanup & payload mismatch (`422` / `200` replay / `409` conflict)** | `IdempotencyServiceTest` (including `releasesRedisLockWhenNonIdempotencyDataIntegrityViolationOccurs`, `releasesRedisLockAndMapsReversalUniqueConstraintViolation`), `IdempotencyAndReversalIT`, `ConcurrencySuiteIT.idempotencyStorm50Threads10KeysCreateExactly10Transactions` |
| **Redis outage fail-safe idempotency** (sequential + parallel duplicate keys stay atomic via PostgreSQL `UNIQUE (initiated_by, idempotency_key)`) | `RedisOutageIdempotencyIT`, `IdempotencyServiceTest.fallsBackToDatabaseWhenRedisIsUnavailableAndReplaysCommittedTransaction`, `IdempotencyServiceTest.doesNotDeleteRedisKeyOnFailureWhenRedisOutageFallbackRan` |
| **Compensating reversals, non-`POSTED` status guard & reversal-vs-spend race safety** (clean reversal or `409 REVERSAL_BALANCE_VIOLATION` / `422 INSUFFICIENT_FUNDS`, never negative) | `ConcurrencySuiteIT.reversalVsTransferRaceNeverProducesNegativeNonOverdraftBalance`, `IdempotencyAndReversalIT`, `LedgerServiceTest.reverseTransactionRejectsNonPostedStatus` |
| **Lock-free snapshot reconciliation without false drift + isolated drift detectors** (`READ ONLY + REPEATABLE READ`, `MAX_STORED_DISCREPANCIES = 1000`, unbalanced tx / global imbalance / non-zero currency total detectors verified in unit mocks and raw-SQL trigger-disabled Postgres ITs) | `ConcurrencySuiteIT.mixedChaosTransfersReversalsAndReconciliationReportNoFalseDrift`, `ReconciliationAndObservabilityIT` (`driftDetectedByRawSqlUnbalancedTransactionsOnly`, `driftDetectedByRawSqlGlobalDebitCreditMismatchWithMatchingAccountBalances`, `driftDetectedByNonZeroPerCurrencySumOnly`), `ReconciliationServiceTest`, `ReconciliationSchedulerAndFilterTest` |
| **API contract, RBAC (`401`/`403`), RFC 7807 `code` + `requestId`, and money precision/range** (4 decimals accepted, 5/0/negative rejected, `NUMERIC(19,4)` handled without overflow) | `ApiContractIT.everyEndpointEnforcesAuthRoleValidationSuccessAndRfc7807Shape`, `ApiContractIT.moneyAmountsValidateFourDecimalsRejectFiveZeroNegativeAndHandleHugeValuesWithoutOverflow`, `AuthAndAccountIT` |
| **Security hardening** (JWT claims, refresh rotation & reuse family revocation, logout, lockout, Bucket4j Redis + in-memory fallback, trusted proxy `X-Forwarded-For`, non-`prod` Swagger CSP, masked logs) | `SecurityHardeningIT`, `ProxyForwardedIpIT`, `RateLimitIpAndRedisOutageIT`, `SecurityHardeningUnitTest`, `JwtTokenProviderTest`, `AuthServiceTest`, `AccountServiceTest` |
