package com.ledgerlock.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

@Component
public class LedgerMetrics {

    private final Counter transfersTotal;
    private final Counter idempotentReplaysTotal;
    private final Counter insufficientFundsTotal;
    private final AtomicInteger lastDriftCount = new AtomicInteger(0);
    private final AtomicLong lastRunEpochSeconds = new AtomicLong(0L);

    public LedgerMetrics(MeterRegistry registry) {
        this.transfersTotal = Counter.builder("transfers_total")
                .description("Total number of committed transfers")
                .register(registry);
        this.idempotentReplaysTotal = Counter.builder("idempotent_replays_total")
                .description("Total number of idempotent request replays")
                .register(registry);
        this.insufficientFundsTotal = Counter.builder("insufficient_funds_total")
                .description("Total number of money movement attempts rejected for insufficient funds")
                .register(registry);

        Gauge.builder("reconciliation_last_drift_count", lastDriftCount, AtomicInteger::get)
                .description("Number of discrepant accounts found in the last reconciliation run")
                .register(registry);
        Gauge.builder("reconciliation_last_run_timestamp", lastRunEpochSeconds, AtomicLong::get)
                .description("Epoch seconds timestamp of the last completed reconciliation run")
                .register(registry);
    }

    public void incrementTransfers() {
        transfersTotal.increment();
    }

    public void incrementIdempotentReplays() {
        idempotentReplaysTotal.increment();
    }

    public void incrementInsufficientFunds() {
        insufficientFundsTotal.increment();
    }

    public void recordReconciliationRun(int driftCount, Instant runTime) {
        lastDriftCount.set(driftCount);
        lastRunEpochSeconds.set(runTime.getEpochSecond());
    }
}
