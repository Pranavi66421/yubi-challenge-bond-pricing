package com.yubi.pricing.engine.pricing;

import com.yubi.pricing.engine.calendar.HolidayCalendar;
import com.yubi.pricing.engine.daycount.DayCountConvention;
import com.yubi.pricing.engine.math.PrecisionMath;
import com.yubi.pricing.engine.model.BondTermSheet;
import com.yubi.pricing.engine.model.CashFlow;
import com.yubi.pricing.engine.model.PricingResult;
import com.yubi.pricing.engine.model.PricingResult.YtmConvergenceStatus;
import com.yubi.pricing.engine.model.YieldCurve;
import com.yubi.pricing.engine.schedule.CashFlowScheduleGenerator;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Deterministic high-precision bond pricing and risk analytics engine.
 * Curve discounting is anchored to {@link YieldCurve#getValuationDate()} via forward discount
 * factors DF(settlement -> payment) = DF(val -> payment) / DF(val -> settlement).
 * YTM is solved via Newton-Raphson with explicit bracketed Bisection fallback and residual verification.
 */
public final class BondPricingEngine {

    private static final BigDecimal YIELD_STEP_TOLERANCE = new BigDecimal("1E-12");
    private static final BigDecimal PRICE_RESIDUAL_TOLERANCE = new BigDecimal("1E-7");
    private static final BigDecimal BISECT_LOW = new BigDecimal("-0.90");
    private static final BigDecimal BISECT_HIGH = new BigDecimal("5.00");
    private static final BigDecimal ONE_BP = new BigDecimal("0.0001");

    private final int maxNewtonIterations;
    private final int maxBisectionIterations;

    public BondPricingEngine() {
        this(60, 140);
    }

    public BondPricingEngine(int maxNewtonIterations, int maxBisectionIterations) {
        if (maxNewtonIterations <= 0 || maxBisectionIterations <= 0) {
            throw new IllegalArgumentException("Solver iteration limits must be positive");
        }
        this.maxNewtonIterations = maxNewtonIterations;
        this.maxBisectionIterations = maxBisectionIterations;
    }

    private record YtmSolution(BigDecimal ytm, YtmConvergenceStatus status) {
    }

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
        if (settlementDate.isBefore(curve.getValuationDate())) {
            throw new IllegalArgumentException(
                    "settlementDate (" + settlementDate + ") cannot precede yieldCurve valuationDate ("
                            + curve.getValuationDate() + ")");
        }

        List<CashFlow> fullSchedule = CashFlowScheduleGenerator.generate(bond, calendar);
        List<CashFlow> remainingSchedule = fullSchedule.stream()
                .filter(cf -> cf.paymentDate().isAfter(settlementDate))
                .toList();

        BigDecimal accrued = computeAccruedInterest(bond, fullSchedule, settlementDate);
        BigDecimal creditSpreadDecimal = bond.creditSpreadBps().divide(PrecisionMath.TEN_THOUSAND, PrecisionMath.MC);

        BigDecimal dirtyPrice = PrecisionMath.ZERO;
        BigDecimal totalRemaining = PrecisionMath.ZERO;

        for (CashFlow cf : remainingSchedule) {
            BigDecimal df = curve.forwardDiscountFactor(settlementDate, cf.paymentDate(), creditSpreadDecimal);
            dirtyPrice = dirtyPrice.add(cf.totalAmount().multiply(df, PrecisionMath.MC), PrecisionMath.MC);
            totalRemaining = totalRemaining.add(cf.totalAmount(), PrecisionMath.MC);
        }

        YtmSolution ytmSol = remainingSchedule.isEmpty()
                ? new YtmSolution(PrecisionMath.ZERO, YtmConvergenceStatus.NOT_APPLICABLE_NO_CASHFLOWS)
                : solveYtm(bond, remainingSchedule, settlementDate, dirtyPrice);

        return buildResult(bond, settlementDate, dirtyPrice, accrued, ytmSol, totalRemaining, remainingSchedule);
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
        BigDecimal totalRemaining = remainingSchedule.stream()
                .map(CashFlow::totalAmount)
                .reduce(PrecisionMath.ZERO, BigDecimal::add);

        YtmConvergenceStatus status = remainingSchedule.isEmpty()
                ? YtmConvergenceStatus.NOT_APPLICABLE_NO_CASHFLOWS
                : YtmConvergenceStatus.CONVERGED_NEWTON;

        return buildResult(bond, settlementDate, dirtyPrice, accrued, new YtmSolution(ytm, status), totalRemaining, remainingSchedule);
    }

    private PricingResult buildResult(
            BondTermSheet bond,
            LocalDate settlementDate,
            BigDecimal rawDirty,
            BigDecimal rawAccrued,
            YtmSolution ytmSol,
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
            BigDecimal ytm = ytmSol.ytm();
            BigDecimal onePlusY = PrecisionMath.ONE.add(ytm, PrecisionMath.MC);
            BigDecimal weightedTimeSum = PrecisionMath.ZERO;
            BigDecimal convexitySum = PrecisionMath.ZERO;

            for (CashFlow cf : remainingSchedule) {
                BigDecimal t = discountTimeYears(bond.dayCount(), settlementDate, cf.paymentDate());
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

            BigDecimal pvUp = presentValueAtYield(bond, remainingSchedule, settlementDate, ytm.add(ONE_BP, PrecisionMath.MC));
            BigDecimal pvDown = presentValueAtYield(bond, remainingSchedule, settlementDate, ytm.subtract(ONE_BP, PrecisionMath.MC));
            dv01 = pvDown.subtract(pvUp, PrecisionMath.MC).divide(PrecisionMath.TWO, PrecisionMath.MC);
        }

        return new PricingResult(
                bond.isin(),
                settlementDate,
                dirty,
                clean,
                accrued,
                PrecisionMath.roundRate(ytmSol.ytm()),
                ytmSol.status(),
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
                        cf.accrualStart(), settlementDate, cf.refPeriodStart(), cf.refPeriodEnd(), freq);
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
            BigDecimal t = discountTimeYears(bond.dayCount(), settlementDate, cf.paymentDate());
            BigDecimal df = PrecisionMath.pow(onePlusY, t.negate());
            pv = pv.add(cf.totalAmount().multiply(df, PrecisionMath.MC), PrecisionMath.MC);
        }
        return pv;
    }

    /**
     * Computes time to payment in years for yield discounting.
     * ACT_ACT_ICMA is an accrual-period convention and uses ACT_365F for continuous/annual yield discounting.
     */
    private static BigDecimal discountTimeYears(DayCountConvention bondDayCount, LocalDate from, LocalDate to) {
        DayCountConvention effective = bondDayCount == DayCountConvention.ACT_ACT_ICMA
                ? DayCountConvention.ACT_365F
                : bondDayCount;
        return effective.yearFraction(from, to);
    }

    private YtmSolution solveYtm(
            BondTermSheet bond,
            List<CashFlow> schedule,
            LocalDate settlementDate,
            BigDecimal targetDirtyPrice
    ) {
        if (targetDirtyPrice.compareTo(PrecisionMath.ZERO) <= 0) {
            throw new IllegalArgumentException("Target dirty price must be positive to solve YTM: " + targetDirtyPrice);
        }

        BigDecimal guess = bond.annualCouponRate().compareTo(PrecisionMath.ZERO) > 0
                ? bond.annualCouponRate()
                : new BigDecimal("0.06");

        BigDecimal y = guess;
        for (int i = 0; i < maxNewtonIterations; i++) {
            BigDecimal onePlusY = PrecisionMath.ONE.add(y, PrecisionMath.MC);
            if (onePlusY.compareTo(new BigDecimal("0.01")) <= 0) {
                break;
            }
            BigDecimal f = PrecisionMath.ZERO;
            BigDecimal df = PrecisionMath.ZERO;
            for (CashFlow cf : schedule) {
                BigDecimal t = discountTimeYears(bond.dayCount(), settlementDate, cf.paymentDate());
                BigDecimal disc = PrecisionMath.pow(onePlusY, t.negate());
                BigDecimal pv = cf.totalAmount().multiply(disc, PrecisionMath.MC);
                f = f.add(pv, PrecisionMath.MC);
                df = df.subtract(t.multiply(pv, PrecisionMath.MC).divide(onePlusY, PrecisionMath.MC), PrecisionMath.MC);
            }
            BigDecimal residual = f.subtract(targetDirtyPrice, PrecisionMath.MC);
            if (residual.abs().compareTo(PRICE_RESIDUAL_TOLERANCE) <= 0) {
                return new YtmSolution(y, YtmConvergenceStatus.CONVERGED_NEWTON);
            }
            if (df.abs().compareTo(new BigDecimal("1E-18")) < 0) {
                break;
            }
            BigDecimal step = residual.divide(df, PrecisionMath.MC);
            BigDecimal nextY = y.subtract(step, PrecisionMath.MC);
            if (step.abs().compareTo(YIELD_STEP_TOLERANCE) <= 0) {
                BigDecimal checkResidual = presentValueAtYield(bond, schedule, settlementDate, nextY)
                        .subtract(targetDirtyPrice, PrecisionMath.MC).abs();
                if (checkResidual.compareTo(PRICE_RESIDUAL_TOLERANCE) <= 0) {
                    return new YtmSolution(nextY, YtmConvergenceStatus.CONVERGED_NEWTON);
                }
            }
            y = nextY;
        }

        // Verify bracketing before Bisection fallback
        BigDecimal fLow = presentValueAtYield(bond, schedule, settlementDate, BISECT_LOW);
        BigDecimal fHigh = presentValueAtYield(bond, schedule, settlementDate, BISECT_HIGH);
        if (targetDirtyPrice.compareTo(fLow) > 0 || targetDirtyPrice.compareTo(fHigh) < 0) {
            throw new IllegalArgumentException(
                    "Target dirty price (" + targetDirtyPrice + ") is not bracketed by yield bounds ["
                            + BISECT_LOW + ", " + BISECT_HIGH + "] (PV range: [" + fHigh + ", " + fLow + "])");
        }

        BigDecimal lo = BISECT_LOW;
        BigDecimal hi = BISECT_HIGH;
        for (int i = 0; i < maxBisectionIterations; i++) {
            BigDecimal mid = lo.add(hi, PrecisionMath.MC).divide(PrecisionMath.TWO, PrecisionMath.MC);
            BigDecimal pvMid = presentValueAtYield(bond, schedule, settlementDate, mid);
            BigDecimal err = pvMid.subtract(targetDirtyPrice, PrecisionMath.MC);
            if (err.abs().compareTo(PRICE_RESIDUAL_TOLERANCE) <= 0
                    || hi.subtract(lo, PrecisionMath.MC).compareTo(YIELD_STEP_TOLERANCE) <= 0) {
                if (err.abs().compareTo(PRICE_RESIDUAL_TOLERANCE) <= 0) {
                    return new YtmSolution(mid, YtmConvergenceStatus.CONVERGED_BISECTION);
                }
            }
            if (err.compareTo(PrecisionMath.ZERO) > 0) {
                lo = mid;
            } else {
                hi = mid;
            }
        }

        BigDecimal finalMid = lo.add(hi, PrecisionMath.MC).divide(PrecisionMath.TWO, PrecisionMath.MC);
        BigDecimal finalErr = presentValueAtYield(bond, schedule, settlementDate, finalMid)
                .subtract(targetDirtyPrice, PrecisionMath.MC).abs();
        if (finalErr.compareTo(PRICE_RESIDUAL_TOLERANCE) > 0) {
            throw new IllegalStateException(
                    "YTM solver failed to converge within " + maxBisectionIterations + " bisection iterations (residual=" + finalErr + ")");
        }
        return new YtmSolution(finalMid, YtmConvergenceStatus.CONVERGED_BISECTION);
    }

    private static void validateSettlement(BondTermSheet bond, LocalDate settlementDate) {
        if (settlementDate.isBefore(bond.issueDate()) || settlementDate.isAfter(bond.maturityDate())) {
            throw new IllegalArgumentException(
                    "settlementDate (" + settlementDate + ") must lie within ["
                            + bond.issueDate() + ", " + bond.maturityDate() + "]");
        }
    }
}
