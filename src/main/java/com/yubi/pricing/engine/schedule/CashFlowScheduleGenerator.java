package com.yubi.pricing.engine.schedule;

import com.yubi.pricing.engine.calendar.HolidayCalendar;
import com.yubi.pricing.engine.daycount.DayCountConvention;
import com.yubi.pricing.engine.math.PrecisionMath;
import com.yubi.pricing.engine.model.AmortizationRule;
import com.yubi.pricing.engine.model.BondTermSheet;
import com.yubi.pricing.engine.model.CashFlow;
import com.yubi.pricing.engine.model.CouponFrequency;
import com.yubi.pricing.engine.model.CouponType;
import com.yubi.pricing.engine.model.StepUpRule;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Generates deterministic contractual cash-flow schedules supporting fixed, zero-coupon,
 * floating, step-up, amortizing bonds, end-of-month preservation, and irregular stub periods.
 */
public final class CashFlowScheduleGenerator {

    private CashFlowScheduleGenerator() {
    }

    public static List<CashFlow> generate(BondTermSheet bond, HolidayCalendar calendar) {
        Objects.requireNonNull(bond, "bond must not be null");
        Objects.requireNonNull(calendar, "calendar must not be null");

        if (bond.couponType() == CouponType.ZERO_COUPON || bond.frequency() == CouponFrequency.ZERO) {
            LocalDate payDate = calendar.adjust(bond.maturityDate(), bond.businessDayConvention());
            BigDecimal yf = bond.dayCount() == DayCountConvention.ACT_ACT_ICMA
                    ? bond.dayCount().yearFraction(bond.issueDate(), bond.maturityDate(), bond.issueDate(), bond.maturityDate(), 1)
                    : bond.dayCount().yearFraction(bond.issueDate(), bond.maturityDate());
            CashFlow redemption = new CashFlow(
                    payDate,
                    bond.issueDate(),
                    bond.maturityDate(),
                    bond.issueDate(),
                    bond.maturityDate(),
                    PrecisionMath.ZERO,
                    PrecisionMath.roundPrice(bond.faceValue()),
                    PrecisionMath.roundPrice(bond.faceValue()),
                    PrecisionMath.roundRate(yf),
                    PrecisionMath.ZERO
            );
            return List.of(redemption);
        }

        List<LocalDate> unadjustedDates = buildUnadjustedPeriodBoundaries(bond);
        int stepMonths = bond.frequency().getMonthsBetweenPayments();
        LocalDate anchor = bond.firstCouponDate() != null ? bond.firstCouponDate() : bond.issueDate();
        boolean preserveEom = isEndOfMonth(anchor);

        List<StepUpRule> sortedStepUps = bond.stepUpRules().stream()
                .sorted(Comparator.comparing(StepUpRule::effectiveDate))
                .toList();
        List<AmortizationRule> sortedAmortizations = bond.amortizationRules().stream()
                .sorted(Comparator.comparing(AmortizationRule::paymentDate))
                .toList();

        List<CashFlow> schedule = new ArrayList<>(unadjustedDates.size() - 1);
        BigDecimal remainingPrincipal = bond.faceValue();
        BigDecimal cumulativeRoundedPrincipal = PrecisionMath.ZERO;
        int freq = bond.frequency().getPaymentsPerYear();
        int appliedAmortRules = 0;

        for (int i = 0; i < unadjustedDates.size() - 1; i++) {
            LocalDate periodStart = unadjustedDates.get(i);
            LocalDate periodEnd = unadjustedDates.get(i + 1);
            if (!periodEnd.isAfter(periodStart)) {
                throw new IllegalStateException("Invalid zero-length or reversed coupon period: " + periodStart + " to " + periodEnd);
            }
            LocalDate payDate = calendar.adjust(periodEnd, bond.businessDayConvention());

            // Determine notional regular reference period for ACT/ACT ICMA stub support
            LocalDate refStart = periodStart;
            LocalDate refEnd = periodEnd;
            boolean isFirst = (i == 0);
            boolean isFinal = (i == unadjustedDates.size() - 2);
            if (isFirst && bond.firstCouponDate() != null) {
                refStart = stepMonthsBackward(periodEnd, stepMonths, preserveEom);
            } else if (isFinal) {
                LocalDate expectedRegularEnd = stepMonthsForward(periodStart, stepMonths, preserveEom);
                if (!expectedRegularEnd.equals(periodEnd)) {
                    refEnd = expectedRegularEnd;
                }
            }

            BigDecimal couponRate = resolveCouponRate(bond, sortedStepUps, periodStart);
            BigDecimal yearFraction = computePeriodYearFraction(
                    bond.dayCount(), periodStart, periodEnd, refStart, refEnd, freq, stepMonths, preserveEom);

            BigDecimal couponAmount = remainingPrincipal
                    .multiply(couponRate, PrecisionMath.MC)
                    .multiply(yearFraction, PrecisionMath.MC);

            BigDecimal principalRepaid;
            if (isFinal) {
                // Reconcile exact total principal repaid == faceValue
                principalRepaid = bond.faceValue().subtract(cumulativeRoundedPrincipal, PrecisionMath.MC);
                // Count any amortization rules falling on maturityDate itself
                for (AmortizationRule rule : sortedAmortizations) {
                    if (rule.paymentDate().isAfter(periodStart) && !rule.paymentDate().isAfter(periodEnd)) {
                        appliedAmortRules++;
                    }
                }
            } else {
                BigDecimal rawAmort = PrecisionMath.ZERO;
                for (AmortizationRule rule : sortedAmortizations) {
                    if (rule.paymentDate().isAfter(periodStart) && !rule.paymentDate().isAfter(periodEnd)) {
                        rawAmort = rawAmort.add(bond.faceValue().multiply(rule.principalFractionRepaid(), PrecisionMath.MC), PrecisionMath.MC);
                        appliedAmortRules++;
                    }
                }
                principalRepaid = PrecisionMath.roundPrice(rawAmort.min(remainingPrincipal));
            }

            BigDecimal roundedPrincipal = PrecisionMath.roundPrice(principalRepaid);
            cumulativeRoundedPrincipal = cumulativeRoundedPrincipal.add(roundedPrincipal, PrecisionMath.MC);
            remainingPrincipal = remainingPrincipal.subtract(roundedPrincipal, PrecisionMath.MC);
            if (remainingPrincipal.compareTo(PrecisionMath.ZERO) < 0) {
                throw new IllegalStateException("Outstanding principal became negative at " + periodEnd);
            }

            BigDecimal roundedCoupon = PrecisionMath.roundPrice(couponAmount);
            BigDecimal total = roundedCoupon.add(roundedPrincipal, PrecisionMath.MC);
            schedule.add(new CashFlow(
                    payDate,
                    periodStart,
                    periodEnd,
                    refStart,
                    refEnd,
                    roundedCoupon,
                    roundedPrincipal,
                    PrecisionMath.roundPrice(total),
                    PrecisionMath.roundRate(yearFraction),
                    PrecisionMath.roundPrice(remainingPrincipal)
            ));
        }

        if (appliedAmortRules != sortedAmortizations.size()) {
            throw new IllegalStateException("Not all AmortizationRules were applied to schedule");
        }

        return List.copyOf(schedule);
    }

    private static BigDecimal computePeriodYearFraction(
            DayCountConvention dayCount,
            LocalDate periodStart,
            LocalDate periodEnd,
            LocalDate refStart,
            LocalDate refEnd,
            int freq,
            int stepMonths,
            boolean preserveEom
    ) {
        if (dayCount != DayCountConvention.ACT_ACT_ICMA) {
            return dayCount.yearFraction(periodStart, periodEnd, refStart, refEnd, freq);
        }
        // Long first stub (periodStart < refStart): walk backward across notional periods per ICMA 251.1
        if (periodStart.isBefore(refStart)) {
            BigDecimal sum = dayCount.yearFraction(refStart, periodEnd, refStart, periodEnd, freq);
            LocalDate cursorEnd = refStart;
            while (periodStart.isBefore(cursorEnd)) {
                LocalDate cursorStart = stepMonthsBackward(cursorEnd, stepMonths, preserveEom);
                LocalDate segStart = periodStart.isAfter(cursorStart) ? periodStart : cursorStart;
                sum = sum.add(dayCount.yearFraction(segStart, cursorEnd, cursorStart, cursorEnd, freq), PrecisionMath.MC);
                cursorEnd = cursorStart;
            }
            return sum;
        }
        // Long final stub (periodEnd > refEnd): walk forward across notional periods per ICMA 251.1
        if (periodEnd.isAfter(refEnd)) {
            BigDecimal sum = dayCount.yearFraction(periodStart, refEnd, refStart, refEnd, freq);
            LocalDate cursorStart = refEnd;
            while (periodEnd.isAfter(cursorStart)) {
                LocalDate cursorEnd = stepMonthsForward(cursorStart, stepMonths, preserveEom);
                LocalDate segEnd = periodEnd.isBefore(cursorEnd) ? periodEnd : cursorEnd;
                sum = sum.add(dayCount.yearFraction(cursorStart, segEnd, cursorStart, cursorEnd, freq), PrecisionMath.MC);
                cursorStart = cursorEnd;
            }
            return sum;
        }
        return dayCount.yearFraction(periodStart, periodEnd, refStart, refEnd, freq);
    }

    private static List<LocalDate> buildUnadjustedPeriodBoundaries(BondTermSheet bond) {
        List<LocalDate> dates = new ArrayList<>();
        int stepMonths = bond.frequency().getMonthsBetweenPayments();
        LocalDate start = bond.issueDate();
        LocalDate maturity = bond.maturityDate();

        dates.add(start);
        if (bond.firstCouponDate() != null && bond.firstCouponDate().equals(maturity)) {
            dates.add(maturity);
            return dates;
        }

        LocalDate anchor = bond.firstCouponDate() != null ? bond.firstCouponDate() : start;
        boolean preserveEom = isEndOfMonth(anchor);
        LocalDate cursor = start;

        if (bond.firstCouponDate() != null) {
            cursor = bond.firstCouponDate();
            dates.add(cursor);
        }

        int stepIndex = 1;
        LocalDate baseCursor = cursor;
        while (true) {
            LocalDate next = stepMonthsForward(baseCursor, stepMonths * stepIndex, preserveEom);
            if (!next.isBefore(maturity)) {
                if (!dates.getLast().equals(maturity)) {
                    dates.add(maturity);
                }
                break;
            }
            dates.add(next);
            stepIndex++;
        }
        return dates;
    }

    private static boolean isEndOfMonth(LocalDate date) {
        return date.getDayOfMonth() == date.lengthOfMonth();
    }

    private static LocalDate stepMonthsForward(LocalDate base, int months, boolean preserveEom) {
        LocalDate shifted = base.plusMonths(months);
        if (preserveEom) {
            return shifted.withDayOfMonth(shifted.lengthOfMonth());
        }
        return shifted;
    }

    private static LocalDate stepMonthsBackward(LocalDate base, int months, boolean preserveEom) {
        LocalDate shifted = base.minusMonths(months);
        if (preserveEom) {
            return shifted.withDayOfMonth(shifted.lengthOfMonth());
        }
        return shifted;
    }

    private static BigDecimal resolveCouponRate(
            BondTermSheet bond,
            List<StepUpRule> stepUps,
            LocalDate periodStart
    ) {
        if (bond.couponType() == CouponType.FLOATING) {
            BigDecimal spreadDecimal = bond.floatingSpreadBps().divide(PrecisionMath.TEN_THOUSAND, PrecisionMath.MC);
            BigDecimal combined = bond.referenceIndexRate().add(spreadDecimal, PrecisionMath.MC);
            return combined.max(PrecisionMath.ZERO);
        }
        BigDecimal effectiveRate = bond.annualCouponRate();
        if (bond.couponType() == CouponType.STEP_UP) {
            for (StepUpRule rule : stepUps) {
                if (!rule.effectiveDate().isAfter(periodStart)) {
                    effectiveRate = rule.newAnnualCouponRate();
                } else {
                    break;
                }
            }
        }
        return effectiveRate;
    }
}
