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
    void invariantCleanPlusAccruedEqualsDirtyAcrossDates() {
        BondTermSheet bond = fixedBond("INE001INV001");
        LocalDate[] settlements = {
                LocalDate.of(2024, 1, 15), // issue date -> accrued = 0
                LocalDate.of(2025, 4, 10), // mid-period
                LocalDate.of(2026, 7, 15), // coupon date
                LocalDate.of(2029, 1, 15)  // maturity date -> dirty = 0 remaining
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

        // Analytical DV01 = ModifiedDuration * DirtyPrice * 0.0001
        double analyticalDv01 = res.modifiedDuration().doubleValue() * res.dirtyPrice().doubleValue() * 0.0001;
        assertThat(res.dv01().doubleValue())
                .isCloseTo(analyticalDv01, org.assertj.core.data.Offset.offset(0.01));
    }

    @Test
    void invariantAmortizingBondConservesTotalPrincipal() {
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
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                List.of(),
                List.of(
                        new AmortizationRule(LocalDate.of(2026, 1, 1), new BigDecimal("0.25")),
                        new AmortizationRule(LocalDate.of(2027, 1, 1), new BigDecimal("0.25"))
                )
        );

        List<CashFlow> schedule = CashFlowScheduleGenerator.generate(amortBond, calendar);
        BigDecimal totalPrincipal = schedule.stream()
                .map(CashFlow::principalAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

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
                DayCountConvention.ACT_365F,
                BusinessDayConvention.UNADJUSTED,
                LocalDate.of(2025, 1, 15),
                LocalDate.of(2027, 1, 15),
                LocalDate.of(2025, 4, 15), // short 3-month first stub
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                List.of(new StepUpRule(LocalDate.of(2026, 1, 1), new BigDecimal("0.0900"))),
                List.of()
        );

        List<CashFlow> schedule = CashFlowScheduleGenerator.generate(stepUp, calendar);
        assertThat(schedule).hasSize(5);
        // First stub coupon (~0.25 yr at 6%) is smaller than last coupon (~0.5 yr at 9%)
        assertThat(schedule.getFirst().couponAmount()).isLessThan(schedule.getLast().couponAmount());
    }

    @Test
    void invariantConcurrentBatchMatchesSequentialBitForBit() {
        LocalDate settlement = LocalDate.of(2026, 6, 1);
        YieldCurve curve = sampleCurve(settlement);
        List<BondTermSheet> batch = java.util.stream.IntStream.range(0, 150)
                .mapToObj(i -> fixedBond("INE001BATCH" + i))
                .toList();

        BatchPricingService batchService = new BatchPricingService(engine);
        var outcome = batchService.priceBatch(batch, curve, settlement, calendar);

        assertThat(outcome.results()).hasSize(150);
        for (int i = 0; i < batch.size(); i++) {
            PricingResult seq = engine.price(batch.get(i), curve, settlement, calendar);
            assertThat(outcome.results().get(i).dirtyPrice()).isEqualByComparingTo(seq.dirtyPrice());
            assertThat(outcome.results().get(i).cleanPrice()).isEqualByComparingTo(seq.cleanPrice());
            assertThat(outcome.results().get(i).yieldToMaturity()).isEqualByComparingTo(seq.yieldToMaturity());
        }
    }

    @Test
    void settlementOutsideBondLifeThrows() {
        BondTermSheet bond = fixedBond("INE001ERR1");
        LocalDate beforeIssue = LocalDate.of(2023, 12, 31);
        assertThatThrownBy(() -> engine.price(bond, sampleCurve(beforeIssue), beforeIssue, calendar))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
