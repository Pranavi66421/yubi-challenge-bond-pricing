package com.yubi.pricing.engine.pricing;

import com.yubi.pricing.engine.calendar.HolidayCalendar;
import com.yubi.pricing.engine.model.BondTermSheet;
import com.yubi.pricing.engine.model.PricingResult;
import com.yubi.pricing.engine.model.YieldCurve;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;

/**
 * High-throughput concurrent batch bond pricing service using bounded Java 21 Virtual Threads.
 * Enforces configurable maxBatchSize, preserves deterministic output ordering,
 * and guarantees bit-for-bit parity with sequential execution.
 */
public final class BatchPricingService {

    public static final int DEFAULT_MAX_BATCH_SIZE = 10_000;

    public record BatchMetrics(
            int totalBonds,
            long totalDurationNanos,
            double throughputBondsPerSec,
            double p50Micros,
            double p95Micros,
            double p99Micros
    ) {
    }

    public record BatchPricingOutcome(
            List<PricingResult> results,
            BatchMetrics metrics
    ) {
    }

    private final BondPricingEngine pricingEngine;
    private final int maxBatchSize;
    private final int maxConcurrentTasks;

    public BatchPricingService(BondPricingEngine pricingEngine) {
        this(pricingEngine, DEFAULT_MAX_BATCH_SIZE, Math.max(4, Runtime.getRuntime().availableProcessors() * 4));
    }

    public BatchPricingService(BondPricingEngine pricingEngine, int maxBatchSize, int maxConcurrentTasks) {
        this.pricingEngine = Objects.requireNonNull(pricingEngine, "pricingEngine must not be null");
        if (maxBatchSize <= 0 || maxConcurrentTasks <= 0) {
            throw new IllegalArgumentException("maxBatchSize and maxConcurrentTasks must be positive");
        }
        this.maxBatchSize = maxBatchSize;
        this.maxConcurrentTasks = maxConcurrentTasks;
    }

    public int getMaxBatchSize() {
        return maxBatchSize;
    }

    public BatchPricingOutcome priceBatch(
            List<BondTermSheet> bonds,
            YieldCurve curve,
            LocalDate settlementDate,
            HolidayCalendar calendar
    ) {
        Objects.requireNonNull(bonds, "bonds must not be null");
        if (bonds.size() > maxBatchSize) {
            throw new IllegalArgumentException(
                    "Batch size (" + bonds.size() + ") exceeds maximum allowed limit of " + maxBatchSize);
        }
        if (bonds.isEmpty()) {
            return new BatchPricingOutcome(List.of(), new BatchMetrics(0, 0L, 0.0, 0.0, 0.0, 0.0));
        }

        int n = bonds.size();
        PricingResult[] orderedResults = new PricingResult[n];
        long[] latenciesNanos = new long[n];
        Semaphore concurrencyGate = new Semaphore(maxConcurrentTasks);

        long batchStart = System.nanoTime();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                final int idx = i;
                final BondTermSheet bond = bonds.get(i);
                futures.add(executor.submit(() -> {
                    concurrencyGate.acquire();
                    try {
                        long t0 = System.nanoTime();
                        orderedResults[idx] = pricingEngine.price(bond, curve, settlementDate, calendar);
                        latenciesNanos[idx] = System.nanoTime() - t0;
                    } finally {
                        concurrencyGate.release();
                    }
                    return null;
                }));
            }
            for (Future<?> f : futures) {
                f.get();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Batch pricing interrupted", e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException re) {
                throw re;
            }
            throw new IllegalStateException("Batch pricing failed", cause);
        }
        long batchDuration = Math.max(1L, System.nanoTime() - batchStart);

        Arrays.sort(latenciesNanos);
        double throughput = (n * 1_000_000_000.0) / batchDuration;
        double p50 = percentileMicros(latenciesNanos, 0.50);
        double p95 = percentileMicros(latenciesNanos, 0.95);
        double p99 = percentileMicros(latenciesNanos, 0.99);

        return new BatchPricingOutcome(
                List.of(orderedResults),
                new BatchMetrics(n, batchDuration, throughput, p50, p95, p99)
        );
    }

    private static double percentileMicros(long[] sortedNanos, double p) {
        int idx = Math.min(sortedNanos.length - 1, Math.max(0, (int) Math.ceil(p * sortedNanos.length) - 1));
        return sortedNanos[idx] / 1_000.0;
    }
}
