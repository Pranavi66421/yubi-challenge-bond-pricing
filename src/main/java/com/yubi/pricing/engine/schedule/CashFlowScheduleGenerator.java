package com.yubi.pricing.engine.schedule;

import com.yubi.pricing.engine.calendar.HolidayCalendar;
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
 * floating, step-up, amortizing bonds, and irregular stub periods.
 */
public final class CashFlowScheduleGenerator {

    private CashFlowScheduleGenerator() {
    }

    public static List<CashFlow> generate(BondTermSheet bond, HolidayCalendar calendar) {
        Objects.requireNonNull(bond, "bond must not be null");
        Objects.requireNonNull(calendar, "calendar must not be null");

        if (bond.couponType() == CouponType.ZERO_COUPON || bond.frequency() == CouponFrequency.ZERO) {
            LocalDate payDate = calendar.adjust(bond.maturityDate(), bond.businessDayConvention());
            BigDecimal yf = bond.dayCount().yearFraction(bond.issueDate(), bond.maturityDate());
            CashFlow redemption = new CashFlow(
                    payDate,
                    bond.issueDate(),
                    bond.maturityDate(),
                    PrecisionMath.ZERO,
                    bond.faceValue(),
                    bond.faceValue(),
                    yf,
                    PrecisionMath.ZERO
            );
            return List.of(redemption);
        }

        List<LocalDate> unadjustedDates = buildUnadjustedPeriodBoundaries(bond);
        List<StepUpRule> sortedStepUps = bond.stepUpRules().stream()
                .sorted(Comparator.comparing(StepUpRule::effectiveDate))
                .toList();
        List<AmortizationRule> sortedAmortizations = bond.amortizationRules().stream()
                .sorted(Comparator.comparing(AmortizationRule::paymentDate))
                .toList();

        List<CashFlow> schedule = new ArrayList<>(unadjustedDates.size() - 1);
        BigDecimal remainingPrincipal = bond.faceValue();
        int freq = bond.frequency().getPaymentsPerYear();

        for (int i = 0; i < unadjustedDates.size() - 1; i++) {
            LocalDate periodStart = unadjustedDates.get(i);
            LocalDate periodEnd = unadjustedDates.get(i + 1);
            LocalDate payDate = calendar.adjust(periodEnd, bond.businessDayConvention());

            BigDecimal couponRate = resolveCouponRate(bond, sortedStepUps, periodStart);
            BigDecimal yearFraction = bond.dayCount().yearFraction(periodStart, periodEnd, periodStart, periodEnd, freq);
            BigDecimal couponAmount = remainingPrincipal
                    .multiply(couponRate, PrecisionMath.MC)
                    .multiply(yearFraction, PrecisionMath.MC);

            boolean isFinal = (i == unadjustedDates.size() - 2);
            BigDecimal principalRepaid;
            if (isFinal) {
                principalRepaid = remainingPrincipal;
            } else {
                principalRepaid = resolveAmortization(bond.faceValue(), remainingPrincipal, sortedAmortizations, periodStart, periodEnd);
            }

            remainingPrincipal = remainingPrincipal.subtract(principalRepaid, PrecisionMath.MC);
            if (remainingPrincipal.compareTo(PrecisionMath.ZERO) < 0) {
                remainingPrincipal = PrecisionMath.ZERO;
            }

            BigDecimal total = couponAmount.add(principalRepaid, PrecisionMath.MC);
            schedule.add(new CashFlow(
                    payDate,
                    periodStart,
                    periodEnd,
                    PrecisionMath.roundPrice(couponAmount),
                    PrecisionMath.roundPrice(principalRepaid),
                    PrecisionMath.roundPrice(total),
                    PrecisionMath.roundRate(yearFraction),
                    PrecisionMath.roundPrice(remainingPrincipal)
            ));
        }

        return List.copyOf(schedule);
    }

    private static List<LocalDate> buildUnadjustedPeriodBoundaries(BondTermSheet bond) {
        List<LocalDate> dates = new ArrayList<>();
        int stepMonths = bond.frequency().getMonthsBetweenPayments();
        LocalDate start = bond.issueDate();
        LocalDate maturity = bond.maturityDate();

        dates.add(start);
        LocalDate cursor;
        if (bond.firstCouponDate() != null) {
            cursor = bond.firstCouponDate();
            if (cursor.isAfter(start) && cursor.isBefore(maturity)) {
                dates.add(cursor);
            }
        } else {
            cursor = start;
        }

        while (true) {
            LocalDate next = cursor.plusMonths(stepMonths);
            if (!next.isBefore(maturity)) {
                dates.add(maturity);
                break;
            }
            dates.add(next);
            cursor = next;
        }
        return dates;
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

    private static BigDecimal resolveAmortization(
            BigDecimal originalFace,
            BigDecimal remainingPrincipal,
            List<AmortizationRule> rules,
            LocalDate periodStart,
            LocalDate periodEnd
    ) {
        BigDecimal repaid = PrecisionMath.ZERO;
        for (AmortizationRule rule : rules) {
            if (rule.paymentDate().isAfter(periodStart) && !rule.paymentDate().isAfter(periodEnd)) {
                repaid = repaid.add(originalFace.multiply(rule.principalFractionRepaid(), PrecisionMath.MC), PrecisionMath.MC);
            }
        }
        return repaid.min(remainingPrincipal);
    }
}
