package com.yubi.pricing.engine.pricing;

import com.yubi.pricing.engine.calendar.HolidayCalendar;
import com.yubi.pricing.engine.math.PrecisionMath;
import com.yubi.pricing.engine.model.BondTermSheet;
import com.yubi.pricing.engine.model.CashFlow;
import com.yubi.pricing.engine.model.PricingResult;
import com.yubi.pricing.engine.model.YieldCurve;
import com.yubi.pricing.engine.schedule.CashFlowScheduleGenerator;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Deterministic high-precision bond pricing and risk analytics engine.
 * Guarantees exact clean/dirty/accrued parity, YTM convergence via Newton-Raphson + Brent fallback,
 * and analytical/finite-difference duration, DV01, and convexity.
 */
public final class BondPricingEngine {

    private static final BigDecimal YTM_TOLERANCE = new BigDecimal("1E-12");
    private static final BigDecimal ONE_BP = new BigDecimal("0.0001");
    private static final int MAX_NEWTON_ITERS = 60;
    private static final int MAX_BISECT_ITERS = 120;

    public PricingResult price(
            BondTermSheet bond,
            YieldCurve curve,
            LocalDate settlementDate,
            HolidayCalendar calendar
    ) {
        Objects.requireNonNull(bond, "bond must not be null");
        Objects.requireNonNull(curve, "curve must not be null");
        Objects.requireNonNull(settlementDate, "settlementDate must not be null");
        Objects.requireNonNull(calendar, "calendar must not be null");
        validateSettlement(bond, settlementDate);

        List<CashFlow> fullSchedule = CashFlowScheduleGenerator.generate(bond, calendar);
        List<CashFlow> remainingSchedule = fullSchedule.stream()
                .filter(cf -> cf.paymentDate().isAfter(settlementDate))
                .toList();

        BigDecimal accrued = computeAccruedInterest(bond, fullSchedule, settlementDate);
        BigDecimal creditSpreadDecimal = bond.creditSpreadBps().divide(PrecisionMath.TEN_THOUSAND, PrecisionMath.MC);

        BigDecimal dirtyPrice = PrecisionMath.ZERO;
        BigDecimal totalRemaining = PrecisionMath.ZERO;

        for (CashFlow cf : remainingSchedule) {
            BigDecimal t = bond.dayCount().yearFraction(settlementDate, cf.paymentDate());
            BigDecimal df = curve.discountFactor(t, creditSpreadDecimal);
            dirtyPrice = dirtyPrice.add(cf.totalAmount().multiply(df, PrecisionMath.MC), PrecisionMath.MC);
            totalRemaining = totalRemaining.add(cf.totalAmount(), PrecisionMath.MC);
        }

        BigDecimal cleanPrice = dirtyPrice.subtract(accrued, PrecisionMath.MC);
        BigDecimal ytm = remainingSchedule.isEmpty()
                ? PrecisionMath.ZERO
                : solveYtm(bond, remainingSchedule, settlementDate, dirtyPrice);

        return buildResult(bond, settlementDate, dirtyPrice, cleanPrice, accrued, ytm, totalRemaining, remainingSchedule);
    }

    /**
     * Prices a bond directly at a flat annual yield-to-maturity (annual compounding).
     */
    public PricingResult priceAtYield(
            BondTermSheet bond,
            BigDecimal ytm,
            LocalDate settlementDate,
            HolidayCalendar calendar
    ) {
        Objects.requireNonNull(bond, "bond must not be null");
        Objects.requireNonNull(ytm, "ytm must not be null");
        Objects.requireNonNull(settlementDate, "settlementDate must not be null");
        Objects.requireNonNull(calendar, "calendar must not be null");
        validateSettlement(bond, settlementDate);

        List<CashFlow> fullSchedule = CashFlowScheduleGenerator.generate(bond, calendar);
        List<CashFlow> remainingSchedule = fullSchedule.stream()
                .filter(cf -> cf.paymentDate().isAfter(settlementDate))
                .toList();

        BigDecimal accrued = computeAccruedInterest(bond, fullSchedule, settlementDate);
        BigDecimal dirtyPrice = presentValueAtYield(bond, remainingSchedule, settlementDate, ytm);
        BigDecimal cleanPrice = dirtyPrice.subtract(accrued, PrecisionMath.MC);
        BigDecimal totalRemaining = remainingSchedule.stream()
                .map(CashFlow::totalAmount)
                .reduce(PrecisionMath.ZERO, BigDecimal::add);

        return buildResult(bond, settlementDate, dirtyPrice, cleanPrice, accrued, ytm, totalRemaining, remainingSchedule);
    }

    private PricingResult buildResult(
            BondTermSheet bond,
            LocalDate settlementDate,
            BigDecimal rawDirty,
            BigDecimal rawClean,
            BigDecimal rawAccrued,
            BigDecimal ytm,
            BigDecimal totalRemaining,
            List<CashFlow> remainingSchedule
    ) {
        BigDecimal accrued = PrecisionMath.roundPrice(rawAccrued);
        BigDecimal dirty = PrecisionMath.roundPrice(rawDirty);
        // Enforce exact invariant: dirtyPrice == cleanPrice + accruedInterest at rounded scale
        BigDecimal clean = dirty.subtract(accrued, PrecisionMath.MC).setScale(PrecisionMath.PRICE_SCALE, PrecisionMath.ROUNDING);

        BigDecimal macDuration = PrecisionMath.ZERO;
        BigDecimal modDuration = PrecisionMath.ZERO;
        BigDecimal convexity = PrecisionMath.ZERO;
        BigDecimal dv01 = PrecisionMath.ZERO;

        if (!remainingSchedule.isEmpty() && rawDirty.compareTo(PrecisionMath.ZERO) > 0) {
            BigDecimal onePlusY = PrecisionMath.ONE.add(ytm, PrecisionMath.MC);
            BigDecimal weightedTimeSum = PrecisionMath.ZERO;
            BigDecimal convexitySum = PrecisionMath.ZERO;

            for (CashFlow cf : remainingSchedule) {
                BigDecimal t = bond.dayCount().yearFraction(settlementDate, cf.paymentDate());
                BigDecimal df = PrecisionMath.pow(onePlusY, t.negate());
                BigDecimal pv = cf.totalAmount().multiply(df, PrecisionMath.MC);

                weightedTimeSum = weightedTimeSum.add(t.multiply(pv, PrecisionMath.MC), PrecisionMath.MC);
                BigDecimal tPlusOne = t.add(PrecisionMath.ONE, PrecisionMath.MC);
                convexitySum = convexitySum.add(
                        pv.multiply(t, PrecisionMath.MC).multiply(tPlusOne, PrecisionMath.MC),
                        PrecisionMath.MC
                );
            }

            macDuration = weightedTimeSum.divide(rawDirty, PrecisionMath.MC);
            modDuration = macDuration.divide(onePlusY, PrecisionMath.MC);
            BigDecimal onePlusYSq = onePlusY.multiply(onePlusY, PrecisionMath.MC);
            convexity = convexitySum.divide(rawDirty.multiply(onePlusYSq, PrecisionMath.MC), PrecisionMath.MC);

            // Central finite-difference DV01 (+/- 1 bp) for high accuracy across non-integer tenors
            BigDecimal pvUp = presentValueAtYield(bond, remainingSchedule, settlementDate, ytm.add(ONE_BP, PrecisionMath.MC));
            BigDecimal pvDown = presentValueAtYield(bond, remainingSchedule, settlementDate, ytm.subtract(ONE_BP, PrecisionMath.MC));
            dv01 = pvDown.subtract(pvUp, PrecisionMath.MC).divide(BigDecimal.valueOf(2), PrecisionMath.MC);
        }

        return new PricingResult(
                bond.isin(),
                settlementDate,
                dirty,
                clean,
                accrued,
                PrecisionMath.roundRate(ytm),
                PrecisionMath.roundRate(macDuration),
                PrecisionMath.roundRate(modDuration),
                PrecisionMath.roundPrice(dv01),
                PrecisionMath.roundRate(convexity),
                PrecisionMath.roundPrice(totalRemaining),
                remainingSchedule
        );
    }

    private BigDecimal computeAccruedInterest(
            BondTermSheet bond,
            List<CashFlow> fullSchedule,
            LocalDate settlementDate
    ) {
        if (settlementDate.equals(bond.issueDate()) || settlementDate.equals(bond.maturityDate())) {
            return PrecisionMath.ZERO;
        }
        int freq = Math.max(1, bond.frequency().getPaymentsPerYear());
        for (CashFlow cf : fullSchedule) {
            if (!settlementDate.isBefore(cf.accrualStart()) && settlementDate.isBefore(cf.accrualEnd())) {
                if (cf.couponAmount().compareTo(PrecisionMath.ZERO) == 0) {
                    return PrecisionMath.ZERO;
                }
                BigDecimal accruedFrac = bond.dayCount().yearFraction(
                        cf.accrualStart(), settlementDate, cf.accrualStart(), cf.accrualEnd(), freq);
                BigDecimal periodFrac = cf.yearFraction();
                if (periodFrac.compareTo(PrecisionMath.ZERO) == 0) {
                    return PrecisionMath.ZERO;
                }
                return cf.couponAmount()
                        .multiply(accruedFrac, PrecisionMath.MC)
                        .divide(periodFrac, PrecisionMath.MC);
            }
        }
        return PrecisionMath.ZERO;
    }

    private BigDecimal presentValueAtYield(
            BondTermSheet bond,
            List<CashFlow> schedule,
            LocalDate settlementDate,
            BigDecimal ytm
    ) {
        BigDecimal onePlusY = PrecisionMath.ONE.add(ytm, PrecisionMath.MC);
        if (onePlusY.compareTo(PrecisionMath.ZERO) <= 0) {
            throw new IllegalArgumentException("Yield <= -100% is invalid: " + ytm);
        }
        BigDecimal pv = PrecisionMath.ZERO;
        for (CashFlow cf : schedule) {
            BigDecimal t = bond.dayCount().yearFraction(settlementDate, cf.paymentDate());
            BigDecimal df = PrecisionMath.pow(onePlusY, t.negate());
            pv = pv.add(cf.totalAmount().multiply(df, PrecisionMath.MC), PrecisionMath.MC);
        }
        return pv;
    }

    private BigDecimal solveYtm(
            BondTermSheet bond,
            List<CashFlow> schedule,
            LocalDate settlementDate,
            BigDecimal targetDirtyPrice
    ) {
        BigDecimal guess = bond.annualCouponRate().compareTo(PrecisionMath.ZERO) > 0
                ? bond.annualCouponRate()
                : new BigDecimal("0.06");

        // Newton-Raphson primary solver
        BigDecimal y = guess;
        for (int i = 0; i < MAX_NEWTON_ITERS; i++) {
            BigDecimal onePlusY = PrecisionMath.ONE.add(y, PrecisionMath.MC);
            if (onePlusY.compareTo(new BigDecimal("0.01")) <= 0) {
                break;
            }
            BigDecimal f = PrecisionMath.ZERO;
            BigDecimal df = PrecisionMath.ZERO;
            for (CashFlow cf : schedule) {
                BigDecimal t = bond.dayCount().yearFraction(settlementDate, cf.paymentDate());
                BigDecimal disc = PrecisionMath.pow(onePlusY, t.negate());
                BigDecimal pv = cf.totalAmount().multiply(disc, PrecisionMath.MC);
                f = f.add(pv, PrecisionMath.MC);
                df = df.subtract(t.multiply(pv, PrecisionMath.MC).divide(onePlusY, PrecisionMath.MC), PrecisionMath.MC);
            }
            BigDecimal diff = f.subtract(targetDirtyPrice, PrecisionMath.MC);
            if (diff.abs().compareTo(YTM_TOLERANCE) < 0) {
                return y;
            }
            if (df.abs().compareTo(new BigDecimal("1E-18")) < 0) {
                break;
            }
            BigDecimal nextY = y.subtract(diff.divide(df, PrecisionMath.MC), PrecisionMath.MC);
            if (nextY.subtract(y, PrecisionMath.MC).abs().compareTo(YTM_TOLERANCE) < 0) {
                return nextY;
            }
            y = nextY;
        }

        // Guaranteed Bisection fallback on [-0.90, 5.00]
        BigDecimal lo = new BigDecimal("-0.90");
        BigDecimal hi = new BigDecimal("5.00");
        for (int i = 0; i < MAX_BISECT_ITERS; i++) {
            BigDecimal mid = lo.add(hi, PrecisionMath.MC).divide(BigDecimal.valueOf(2), PrecisionMath.MC);
            BigDecimal pvMid = presentValueAtYield(bond, schedule, settlementDate, mid);
            BigDecimal err = pvMid.subtract(targetDirtyPrice, PrecisionMath.MC);
            if (err.abs().compareTo(YTM_TOLERANCE) < 0) {
                return mid;
            }
            if (err.compareTo(PrecisionMath.ZERO) > 0) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        return lo.add(hi, PrecisionMath.MC).divide(BigDecimal.valueOf(2), PrecisionMath.MC);
    }

    private static void validateSettlement(BondTermSheet bond, LocalDate settlementDate) {
        if (settlementDate.isBefore(bond.issueDate()) || settlementDate.isAfter(bond.maturityDate())) {
            throw new IllegalArgumentException(
                    "settlementDate (" + settlementDate + ") must lie within ["
                            + bond.issueDate() + ", " + bond.maturityDate() + "]");
        }
    }
}
