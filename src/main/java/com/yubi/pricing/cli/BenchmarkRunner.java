package com.yubi.pricing.cli;

import com.yubi.pricing.engine.calendar.BusinessDayConvention;
import com.yubi.pricing.engine.calendar.HolidayCalendar;
import com.yubi.pricing.engine.daycount.DayCountConvention;
import com.yubi.pricing.engine.math.PrecisionMath;
import com.yubi.pricing.engine.model.AmortizationRule;
import com.yubi.pricing.engine.model.BondTermSheet;
import com.yubi.pricing.engine.model.CouponFrequency;
import com.yubi.pricing.engine.model.CouponType;
import com.yubi.pricing.engine.model.DemandPoint;
import com.yubi.pricing.engine.model.ElasticityResult;
import com.yubi.pricing.engine.model.PricingResult;
import com.yubi.pricing.engine.model.StepUpRule;
import com.yubi.pricing.engine.model.YieldCurve;
import com.yubi.pricing.engine.pricing.BatchPricingService;
import com.yubi.pricing.engine.pricing.BondPricingEngine;
import com.yubi.pricing.engine.pricing.DemandElasticityEngine;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * End-to-end CLI evaluation and benchmark runner triggered via `--benchmark`
 * or environment variable `YUBI_MODE=benchmark`.
 */
@Component
public class BenchmarkRunner implements CommandLineRunner {

    private final BondPricingEngine pricingEngine;
    private final BatchPricingService batchPricingService;
    private final DemandElasticityEngine elasticityEngine;

    public BenchmarkRunner(
            BondPricingEngine pricingEngine,
            BatchPricingService batchPricingService,
            DemandElasticityEngine elasticityEngine
    ) {
        this.pricingEngine = pricingEngine;
        this.batchPricingService = batchPricingService;
        this.elasticityEngine = elasticityEngine;
    }

    @Override
    public void run(String... args) {
        boolean shouldRun = Arrays.asList(args).contains("--benchmark")
                || "benchmark".equalsIgnoreCase(System.getenv("YUBI_MODE"));
        if (!shouldRun) {
            return;
        }

        LocalDate settlement = LocalDate.of(2026, 6, 15);
        HolidayCalendar calendar = HolidayCalendar.of("IN_FIXED_INCOME", Set.of(
                LocalDate.of(2026, 1, 26),
                LocalDate.of(2026, 8, 15),
                LocalDate.of(2026, 10, 2)
        ));
        YieldCurve curve = new YieldCurve(settlement, List.of(
                new YieldCurve.TenorRate(new BigDecimal("0.25"), new BigDecimal("0.0640")),
                new YieldCurve.TenorRate(new BigDecimal("1.00"), new BigDecimal("0.0665")),
                new YieldCurve.TenorRate(new BigDecimal("3.00"), new BigDecimal("0.0690")),
                new YieldCurve.TenorRate(new BigDecimal("5.00"), new BigDecimal("0.0715")),
                new YieldCurve.TenorRate(new BigDecimal("10.00"), new BigDecimal("0.0740"))
        ));

        int portfolioSize = 5_000;
        List<BondTermSheet> portfolio = buildSyntheticPortfolio(portfolioSize);

        // Warmup JVM JIT
        batchPricingService.priceBatch(portfolio.subList(0, 500), curve, settlement, calendar);
        for (int i = 0; i < 500; i++) {
            pricingEngine.price(portfolio.get(i), curve, settlement, calendar);
        }

        // Sequential baseline
        long seqStart = System.nanoTime();
        List<PricingResult> sequentialResults = new ArrayList<>(portfolioSize);
        for (BondTermSheet bond : portfolio) {
            sequentialResults.add(pricingEngine.price(bond, curve, settlement, calendar));
        }
        long seqNanos = Math.max(1L, System.nanoTime() - seqStart);
        double seqThroughput = (portfolioSize * 1_000_000_000.0) / seqNanos;

        // Concurrent benchmark + heap delta observation
        Runtime rt = Runtime.getRuntime();
        long heapBefore = rt.totalMemory() - rt.freeMemory();
        var outcome = batchPricingService.priceBatch(portfolio, curve, settlement, calendar);
        long heapAfter = rt.totalMemory() - rt.freeMemory();
        var metrics = outcome.metrics();
        double speedup = metrics.throughputBondsPerSec() / seqThroughput;

        // Invariant & full-field parity audit across all 5,000 bonds
        int parityViolations = 0;
        int fullFieldMismatches = 0;
        for (int i = 0; i < portfolioSize; i++) {
            PricingResult conc = outcome.results().get(i);
            PricingResult seq = sequentialResults.get(i);

            if (conc.cleanPrice().add(conc.accruedInterest()).compareTo(conc.dirtyPrice()) != 0) {
                parityViolations++;
            }
            boolean exactMatch = conc.dirtyPrice().equals(seq.dirtyPrice())
                    && conc.cleanPrice().equals(seq.cleanPrice())
                    && conc.accruedInterest().equals(seq.accruedInterest())
                    && conc.yieldToMaturity().equals(seq.yieldToMaturity())
                    && conc.ytmStatus() == seq.ytmStatus()
                    && conc.macaulayDuration().equals(seq.macaulayDuration())
                    && conc.modifiedDuration().equals(seq.modifiedDuration())
                    && conc.dv01().equals(seq.dv01())
                    && conc.convexity().equals(seq.convexity());
            if (!exactMatch) {
                fullFieldMismatches++;
            }
        }

        PricingResult sampleBond = outcome.results().getFirst();
        List<DemandPoint> demandCurve = List.of(
                new DemandPoint(new BigDecimal("940.00"), new BigDecimal("21000")),
                new DemandPoint(new BigDecimal("960.00"), new BigDecimal("18000")),
                new DemandPoint(new BigDecimal("990.00"), new BigDecimal("14000")),
                new DemandPoint(new BigDecimal("1010.00"), new BigDecimal("11000")),
                new DemandPoint(new BigDecimal("1040.00"), new BigDecimal("7200"))
        );
        ElasticityResult elasticity = elasticityEngine.evaluate(
                sampleBond.isin(),
                demandCurve,
                sampleBond.cleanPrice(),
                new BigDecimal("-5.00"),
                new BigDecimal("8.50")
        );

        System.out.println("=== YUBI HIGH-PRECISION BOND PRICING ENGINE — BENCHMARK REPORT ===");
        System.out.printf("Portfolio Size       : %d bonds%n", metrics.totalBonds());
        System.out.printf("Sequential Baseline  : %.2f ms (%.1f bonds/sec)%n", seqNanos / 1_000_000.0, seqThroughput);
        System.out.printf("Concurrent Batch     : %.2f ms (%.1f bonds/sec, %.2fx speedup)%n",
                metrics.totalDurationNanos() / 1_000_000.0, metrics.throughputBondsPerSec(), speedup);
        System.out.printf("Latency p50/p95/p99  : %.1f us / %.1f us / %.1f us%n",
                metrics.p50Micros(), metrics.p95Micros(), metrics.p99Micros());
        System.out.printf("Heap Delta Observed  : %.2f MB%n", (heapAfter - heapBefore) / (1024.0 * 1024.0));
        System.out.printf("Clean+Accrued=Dirty  : %d violations (all %d bonds)%n", parityViolations, portfolioSize);
        System.out.printf("Full-Field Parity    : %d mismatches (all %d bonds)%n", fullFieldMismatches, portfolioSize);
        System.out.printf("Sample Bond (%s): Dirty=%s, Clean=%s, Accrued=%s, YTM=%s (%s), ModDur=%s, DV01=%s%n",
                sampleBond.isin(), sampleBond.dirtyPrice(), sampleBond.cleanPrice(),
                sampleBond.accruedInterest(), sampleBond.yieldToMaturity(), sampleBond.ytmStatus(),
                sampleBond.modifiedDuration(), sampleBond.dv01());
        System.out.printf("Demand Elasticity    : Arc=%s, Point=%s, SemiElas/bp=%s, Regime=%s, Extrapolated=%s%n",
                elasticity.arcPriceElasticity(), elasticity.pointPriceElasticity(),
                elasticity.yieldSemiElasticityPerBp(), elasticity.elasticityRegime(), elasticity.extrapolated());
        System.out.println("===================================================================");
    }

    private List<BondTermSheet> buildSyntheticPortfolio(int count) {
        List<BondTermSheet> bonds = new ArrayList<>(count);
        DayCountConvention[] dayCounts = DayCountConvention.values();
        CouponFrequency[] freqs = {CouponFrequency.SEMI_ANNUAL, CouponFrequency.ANNUAL, CouponFrequency.QUARTERLY};

        for (int i = 0; i < count; i++) {
            String isin = String.format("INE000YUBI%04d", i);
            DayCountConvention dc = dayCounts[i % dayCounts.length];
            CouponFrequency freq = freqs[i % freqs.length];
            LocalDate issue = LocalDate.of(2024, 1, 15).plusDays(i % 90);
            LocalDate maturity = issue.plusYears(3 + (i % 8));
            BigDecimal coupon = new BigDecimal("0.065").add(
                    BigDecimal.valueOf((i % 25) * 0.001), PrecisionMath.MC);
            BigDecimal creditSpread = BigDecimal.valueOf(50 + (i % 150));

            int mod = i % 5;
            if (mod == 0) {
                bonds.add(new BondTermSheet(
                        isin, new BigDecimal("1000"), BigDecimal.ZERO,
                        CouponType.ZERO_COUPON, CouponFrequency.ZERO, dc,
                        BusinessDayConvention.MODIFIED_FOLLOWING, issue, maturity, null,
                        BigDecimal.ZERO, BigDecimal.ZERO, creditSpread, List.of(), List.of()
                ));
            } else if (mod == 1) {
                bonds.add(new BondTermSheet(
                        isin, new BigDecimal("1000"), coupon,
                        CouponType.STEP_UP, freq, dc,
                        BusinessDayConvention.MODIFIED_FOLLOWING, issue, maturity, null,
                        BigDecimal.ZERO, BigDecimal.ZERO, creditSpread,
                        List.of(new StepUpRule(issue.plusYears(2), coupon.add(new BigDecimal("0.01")))),
                        List.of()
                ));
            } else if (mod == 2) {
                bonds.add(new BondTermSheet(
                        isin, new BigDecimal("1000"), coupon,
                        CouponType.AMORTIZING, freq, dc,
                        BusinessDayConvention.FOLLOWING, issue, maturity, null,
                        BigDecimal.ZERO, BigDecimal.ZERO, creditSpread,
                        List.of(),
                        List.of(new AmortizationRule(issue.plusYears(1), new BigDecimal("0.25")))
                ));
            } else {
                bonds.add(new BondTermSheet(
                        isin, new BigDecimal("1000"), coupon,
                        CouponType.FIXED, freq, dc,
                        BusinessDayConvention.MODIFIED_FOLLOWING, issue, maturity, null,
                        BigDecimal.ZERO, BigDecimal.ZERO, creditSpread, List.of(), List.of()
                ));
            }
        }
        return bonds;
    }
}
