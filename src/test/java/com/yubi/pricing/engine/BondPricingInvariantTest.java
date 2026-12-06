package com.yubi.pricing.engine;

import com.yubi.pricing.engine.calendar.BusinessDayConvention;
import com.yubi.pricing.engine.calendar.HolidayCalendar;
import com.yubi.pricing.engine.daycount.DayCountConvention;
import com.yubi.pricing.engine.model.AmortizationRule;
import com.yubi.pricing.engine.model.BondTermSheet;
import com.yubi.pricing.engine.model.CashFlow;
import com.yubi.pricing.engine.model.CouponFrequency;
import com.yubi.pricing.engine.model.CouponType;
import com.yubi.pricing.engine.model.PricingResult;
import com.yubi.pricing.engine.model.PricingResult.YtmConvergenceStatus;
import com.yubi.pricing.engine.model.StepUpRule;
import com.yubi.pricing.engine.model.YieldCurve;
import com.yubi.pricing.engine.pricing.BatchPricingService;
import com.yubi.pricing.engine.pricing.BondPricingEngine;
import com.yubi.pricing.engine.schedule.CashFlowScheduleGenerator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BondPricingInvariantTest {

    private final BondPricingEngine engine = new BondPricingEngine();
    private final HolidayCalendar calendar = HolidayCalendar.weekendsOnly();

    private YieldCurve sampleCurve(LocalDate valDate) {
        return new YieldCurve(valDate, List.of(
                new YieldCurve.TenorRate(new BigDecimal("0.5"), new BigDecimal("0.0620")),
                new YieldCurve.TenorRate(new BigDecimal("2.0"), new BigDecimal("0.0670")),
                new YieldCurve.TenorRate(new BigDecimal("5.0"), new BigDecimal("0.0720")),
                new YieldCurve.TenorRate(new BigDecimal("10.0"), new BigDecimal("0.0760"))
        ));
    }

    private BondTermSheet fixedBond(String isin) {
        return new BondTermSheet(
                isin,
                new BigDecimal("1000.00"),
                new BigDecimal("0.0800"),
                CouponType.FIXED,
                CouponFrequency.SEMI_ANNUAL,
                DayCountConvention.ACT_ACT_ISDA,
                BusinessDayConvention.MODIFIED_FOLLOWING,
                LocalDate.of(2024, 1, 15),
                LocalDate.of(2029, 1, 15),
                null,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                new BigDecimal("100"),
                List.of(),
                List.of()
        );
    }

    @Test
    void textbookParBondAndZeroCouponExactValues() {
        // 2-year annual 10% bond priced at flat 10% yield on 30/360 = exact par 1000.00
        BondTermSheet parBond = new BondTermSheet(
                "INE001PAR001",
                new BigDecimal("1000.00"),
                new BigDecimal("0.10"),
                CouponType.FIXED,
                CouponFrequency.ANNUAL,
                DayCountConvention.THIRTY_360_US,
                BusinessDayConvention.UNADJUSTED,
                LocalDate.of(2025, 1, 1),
                LocalDate.of(2027, 1, 1),
                null,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                List.of(),
                List.of()
        );
        PricingResult parRes = engine.priceAtYield(parBond, new BigDecimal("0.10"), LocalDate.of(2025, 1, 1), calendar);
        assertThat(parRes.cleanPrice().doubleValue()).isCloseTo(1000.0, org.assertj.core.data.Offset.offset(1e-6));
        assertThat(parRes.accruedInterest()).isEqualByComparingTo(BigDecimal.ZERO);

        // 2-year zero-coupon bond (730 days ACT/365F) at 10% yield -> 1000 / 1.1^2 = 826.44628099
        BondTermSheet zeroBond = new BondTermSheet(
                "INE001ZERO01",
                new BigDecimal("1000.00"),
                BigDecimal.ZERO,
                CouponType.ZERO_COUPON,
                CouponFrequency.ZERO,
                DayCountConvention.ACT_365F,
                BusinessDayConvention.UNADJUSTED,
                LocalDate.of(2025, 1, 1),
                LocalDate.of(2027, 1, 1),
                null,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                List.of(),
                List.of()
        );
        PricingResult zeroRes = engine.priceAtYield(zeroBond, new BigDecimal("0.10"), LocalDate.of(2025, 1, 1), calendar);
        assertThat(zeroRes.dirtyPrice().doubleValue()).isCloseTo(826.44628099, org.assertj.core.data.Offset.offset(1e-6));
    }

    @Test
    void curveValuationDatePolicyForwardDiscountsAndRejectsBeforeCurveDate() {
        BondTermSheet bond = fixedBond("INE001VALDT1");
        LocalDate curveValDate = LocalDate.of(2026, 1, 15);
        YieldCurve curve = sampleCurve(curveValDate);

        // Settlement before curve valuationDate is rejected
        LocalDate beforeCurve = LocalDate.of(2026, 1, 10);
        assertThatThrownBy(() -> engine.price(bond, curve, beforeCurve, calendar))
                .isInstanceOf(IllegalArgumentException.class);

        // Settlement after curve valuationDate uses DF(val -> pay) / DF(val -> settle)
        LocalDate laterSettlement = LocalDate.of(2026, 6, 15);
        PricingResult res = engine.price(bond, curve, laterSettlement, calendar);
        assertThat(res.dirtyPrice()).isPositive();
        assertThat(res.ytmStatus()).isEqualTo(YtmConvergenceStatus.CONVERGED_NEWTON);
    }

    @Test
    void ytmSolverHandlesNegativeYieldZeroCouponAndFailureModes() {
        BondTermSheet zeroBond = new BondTermSheet(
                "INE001ZSOLV1",
                new BigDecimal("1000.00"),
                BigDecimal.ZERO,
                CouponType.ZERO_COUPON,
                CouponFrequency.ZERO,
                DayCountConvention.ACT_365F,
                BusinessDayConvention.UNADJUSTED,
                LocalDate.of(2025, 1, 1),
                LocalDate.of(2028, 1, 1),
                null,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                List.of(),
                List.of()
        );
        YieldCurve negativeCurve = new YieldCurve(LocalDate.of(2025, 1, 1), List.of(
                new YieldCurve.TenorRate(new BigDecimal("1.0"), new BigDecimal("-0.015")),
                new YieldCurve.TenorRate(new BigDecimal("5.0"), new BigDecimal("-0.010"))
        ));
        PricingResult res = engine.price(zeroBond, negativeCurve, LocalDate.of(2025, 1, 1), calendar);
        assertThat(res.yieldToMaturity().doubleValue()).isLessThan(0.0);
        assertThat(res.dirtyPrice().doubleValue()).isGreaterThan(1000.0);

        // 1-iteration solver fails to converge on non-trivial bond -> explicit IllegalStateException
        BondPricingEngine strictOneIter = new BondPricingEngine(1, 1);
        assertThatThrownBy(() -> strictOneIter.price(fixedBond("INE001FAIL1"), sampleCurve(LocalDate.of(2026, 1, 15)), LocalDate.of(2026, 1, 15), calendar))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void invariantCleanPlusAccruedEqualsDirtyAcrossDates() {
        BondTermSheet bond = fixedBond("INE001INV001");
        LocalDate[] settlements = {
                LocalDate.of(2024, 1, 15),
                LocalDate.of(2025, 4, 10),
                LocalDate.of(2026, 7, 15),
                LocalDate.of(2029, 1, 15)
        };

        for (LocalDate s : settlements) {
            PricingResult res = engine.price(bond, sampleCurve(s), s, calendar);
            assertThat(res.cleanPrice().add(res.accruedInterest()))
                    .isEqualByComparingTo(res.dirtyPrice());
        }
        assertThat(engine.price(bond, sampleCurve(settlements[0]), settlements[0], calendar).accruedInterest())
                .isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void invariantPriceStrictlyDecreasesAsYieldIncreases() {
        BondTermSheet bond = fixedBond("INE001INV002");
        LocalDate settlement = LocalDate.of(2026, 3, 1);

        BigDecimal[] yields = {
                new BigDecimal("-0.01"),
                new BigDecimal("0.00"),
                new BigDecimal("0.04"),
                new BigDecimal("0.08"),
                new BigDecimal("0.15")
        };

        BigDecimal prevPrice = null;
        for (BigDecimal y : yields) {
            PricingResult res = engine.priceAtYield(bond, y, settlement, calendar);
            if (prevPrice != null) {
                assertThat(res.dirtyPrice()).isLessThan(prevPrice);
            }
            prevPrice = res.dirtyPrice();
        }
    }

    @Test
    void invariantYtmRoundTripMatchesDirtyPrice() {
        BondTermSheet bond = fixedBond("INE001INV003");
        LocalDate settlement = LocalDate.of(2026, 5, 20);
        PricingResult curvePriced = engine.price(bond, sampleCurve(settlement), settlement, calendar);
        PricingResult ytmRepriced = engine.priceAtYield(bond, curvePriced.yieldToMaturity(), settlement, calendar);

        assertThat(ytmRepriced.dirtyPrice().doubleValue())
                .isCloseTo(curvePriced.dirtyPrice().doubleValue(), org.assertj.core.data.Offset.offset(1e-5));
    }

    @Test
    void invariantDv01MatchesModifiedDurationApproximation() {
        BondTermSheet bond = fixedBond("INE001INV004");
        LocalDate settlement = LocalDate.of(2026, 5, 20);
        PricingResult res = engine.price(bond, sampleCurve(settlement), settlement, calendar);

        double analyticalDv01 = res.modifiedDuration().doubleValue() * res.dirtyPrice().doubleValue() * 0.0001;
        assertThat(res.dv01().doubleValue())
                .isCloseTo(analyticalDv01, org.assertj.core.data.Offset.offset(0.01));
    }

    @Test
    void scheduleHandlesFirstCouponEqualMaturityAndEndOfMonthLeapYear() {
        // First coupon == maturity -> 1 single period
        BondTermSheet singlePeriod = new BondTermSheet(
                "INE001ONEP01",
                new BigDecimal("1000.00"),
                new BigDecimal("0.06"),
                CouponType.FIXED,
                CouponFrequency.SEMI_ANNUAL,
                DayCountConvention.ACT_365F,
                BusinessDayConvention.UNADJUSTED,
                LocalDate.of(2026, 1, 15),
                LocalDate.of(2026, 7, 15),
                LocalDate.of(2026, 7, 15),
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, List.of(), List.of()
        );
        assertThat(CashFlowScheduleGenerator.generate(singlePeriod, calendar)).hasSize(1);

        // EOM leap year (2024-02-29) semi-annual -> 2024-08-31, 2025-02-28, 2025-08-31, 2026-02-28
        BondTermSheet eomBond = new BondTermSheet(
                "INE001EOM001",
                new BigDecimal("1000.00"),
                new BigDecimal("0.06"),
                CouponType.FIXED,
                CouponFrequency.SEMI_ANNUAL,
                DayCountConvention.ACT_ACT_ICMA,
                BusinessDayConvention.UNADJUSTED,
                LocalDate.of(2024, 2, 29),
                LocalDate.of(2026, 2, 28),
                null,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, List.of(), List.of()
        );
        List<CashFlow> eomSchedule = CashFlowScheduleGenerator.generate(eomBond, calendar);
        assertThat(eomSchedule).extracting(CashFlow::paymentDate).containsExactly(
                LocalDate.of(2024, 8, 31),
                LocalDate.of(2025, 2, 28),
                LocalDate.of(2025, 8, 31),
                LocalDate.of(2026, 2, 28)
        );
    }

    @Test
    void amortizationValidationAndConservation() {
        // Reject out-of-life amortization rule
        assertThatThrownBy(() -> new BondTermSheet(
                "INE001AMERR1", new BigDecimal("1000"), new BigDecimal("0.07"),
                CouponType.AMORTIZING, CouponFrequency.ANNUAL, DayCountConvention.ACT_365F,
                BusinessDayConvention.FOLLOWING, LocalDate.of(2025, 1, 1), LocalDate.of(2028, 1, 1),
                null, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, List.of(),
                List.of(new AmortizationRule(LocalDate.of(2029, 1, 1), new BigDecimal("0.50")))
        )).isInstanceOf(IllegalArgumentException.class);

        // Reject cumulative amortization > 1.0
        assertThatThrownBy(() -> new BondTermSheet(
                "INE001AMERR2", new BigDecimal("1000"), new BigDecimal("0.07"),
                CouponType.AMORTIZING, CouponFrequency.ANNUAL, DayCountConvention.ACT_365F,
                BusinessDayConvention.FOLLOWING, LocalDate.of(2025, 1, 1), LocalDate.of(2028, 1, 1),
                null, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, List.of(),
                List.of(
                        new AmortizationRule(LocalDate.of(2026, 1, 1), new BigDecimal("0.60")),
                        new AmortizationRule(LocalDate.of(2027, 1, 1), new BigDecimal("0.50"))
                )
        )).isInstanceOf(IllegalArgumentException.class);

        // Valid multi-amortization reconciles exact principal
        BondTermSheet amortBond = new BondTermSheet(
                "INE001AMORT1",
                new BigDecimal("1000.00"),
                new BigDecimal("0.0750"),
                CouponType.AMORTIZING,
                CouponFrequency.ANNUAL,
                DayCountConvention.THIRTY_360_US,
                BusinessDayConvention.FOLLOWING,
                LocalDate.of(2025, 1, 1),
                LocalDate.of(2029, 1, 1),
                null,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, List.of(),
                List.of(
                        new AmortizationRule(LocalDate.of(2026, 1, 1), new BigDecimal("0.25")),
                        new AmortizationRule(LocalDate.of(2027, 1, 1), new BigDecimal("0.25"))
                )
        );
        List<CashFlow> schedule = CashFlowScheduleGenerator.generate(amortBond, calendar);
        BigDecimal totalPrincipal = schedule.stream().map(CashFlow::principalAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(totalPrincipal).isEqualByComparingTo(new BigDecimal("1000.00"));
        assertThat(schedule.getLast().remainingNotional()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void stepUpAndStubPeriodsGenerateExpectedCashFlows() {
        BondTermSheet stepUp = new BondTermSheet(
                "INE001STEP01",
                new BigDecimal("1000.00"),
                new BigDecimal("0.0600"),
                CouponType.STEP_UP,
                CouponFrequency.SEMI_ANNUAL,
                DayCountConvention.ACT_ACT_ICMA,
                BusinessDayConvention.UNADJUSTED,
                LocalDate.of(2025, 1, 15),
                LocalDate.of(2027, 4, 15),
                LocalDate.of(2025, 4, 15),
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                List.of(new StepUpRule(LocalDate.of(2026, 1, 1), new BigDecimal("0.0900"))),
                List.of()
        );

        List<CashFlow> schedule = CashFlowScheduleGenerator.generate(stepUp, calendar);
        assertThat(schedule).hasSize(5);
        assertThat(schedule.getFirst().couponAmount()).isLessThan(schedule.getLast().couponAmount());
    }

    @Test
    void invariantConcurrentBatchMatchesSequentialAndEnforcesMaxSize() {
        LocalDate settlement = LocalDate.of(2026, 6, 1);
        YieldCurve curve = sampleCurve(settlement);
        List<BondTermSheet> batch = java.util.stream.IntStream.range(0, 150)
                .mapToObj(i -> fixedBond("INE001BATCH" + i))
                .toList();

        BatchPricingService batchService = new BatchPricingService(engine, 200, 16);
        var outcome = batchService.priceBatch(batch, curve, settlement, calendar);

        assertThat(outcome.results()).hasSize(150);
        for (int i = 0; i < batch.size(); i++) {
            PricingResult seq = engine.price(batch.get(i), curve, settlement, calendar);
            assertThat(outcome.results().get(i).dirtyPrice()).isEqualByComparingTo(seq.dirtyPrice());
            assertThat(outcome.results().get(i).cleanPrice()).isEqualByComparingTo(seq.cleanPrice());
            assertThat(outcome.results().get(i).yieldToMaturity()).isEqualByComparingTo(seq.yieldToMaturity());
        }

        BatchPricingService tightLimit = new BatchPricingService(engine, 10, 4);
        assertThatThrownBy(() -> tightLimit.priceBatch(batch, curve, settlement, calendar))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void settlementOutsideBondLifeThrows() {
        BondTermSheet bond = fixedBond("INE001ERR1");
        LocalDate beforeIssue = LocalDate.of(2023, 12, 31);
        assertThatThrownBy(() -> engine.price(bond, sampleCurve(beforeIssue), beforeIssue, calendar))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
