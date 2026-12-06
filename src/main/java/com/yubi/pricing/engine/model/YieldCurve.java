package com.yubi.pricing.engine.model;

import com.yubi.pricing.engine.daycount.DayCountConvention;
import com.yubi.pricing.engine.math.PrecisionMath;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Immutable zero-coupon yield curve anchored to an explicit valuationDate.
 * Uses annual compounding convention DF(t) = (1 + r(t) + spread)^(-t),
 * piecewise-linear zero-rate interpolation, and flat extrapolation beyond boundary tenors.
 * Curve tenors are measured in ACT_365F years from valuationDate.
 */
public final class YieldCurve {

    public static final DayCountConvention CURVE_DAY_COUNT = DayCountConvention.ACT_365F;

    public record TenorRate(BigDecimal tenorYears, BigDecimal zeroRate) {
        public TenorRate {
            Objects.requireNonNull(tenorYears, "tenorYears must not be null");
            Objects.requireNonNull(zeroRate, "zeroRate must not be null");
            if (tenorYears.compareTo(BigDecimal.ZERO) < 0) {
                throw new IllegalArgumentException("tenorYears must be non-negative");
            }
            if (zeroRate.compareTo(new BigDecimal("-1.0")) <= 0) {
                throw new IllegalArgumentException("zeroRate must be > -100% (-1.0): " + zeroRate);
            }
        }
    }

    private final LocalDate valuationDate;
    private final List<TenorRate> points;

    public YieldCurve(LocalDate valuationDate, List<TenorRate> points) {
        this.valuationDate = Objects.requireNonNull(valuationDate, "valuationDate must not be null");
        if (points == null || points.isEmpty()) {
            throw new IllegalArgumentException("YieldCurve requires at least one tenor point");
        }
        this.points = points.stream()
                .sorted(Comparator.comparing(TenorRate::tenorYears))
                .toList();
        for (int i = 1; i < this.points.size(); i++) {
            if (this.points.get(i).tenorYears().compareTo(this.points.get(i - 1).tenorYears()) == 0) {
                throw new IllegalArgumentException("Duplicate tenorYears in YieldCurve: " + this.points.get(i).tenorYears());
            }
        }
    }

    public LocalDate getValuationDate() {
        return valuationDate;
    }

    public List<TenorRate> getPoints() {
        return points;
    }

    /**
     * Returns the interpolated annual-compounded zero rate for t >= 0 (flat extrapolation at boundaries).
     */
    public BigDecimal zeroRateAt(BigDecimal tYears) {
        if (tYears.compareTo(BigDecimal.ZERO) <= 0) {
            return points.getFirst().zeroRate();
        }
        if (points.size() == 1 || tYears.compareTo(points.getFirst().tenorYears()) <= 0) {
            return points.getFirst().zeroRate();
        }
        if (tYears.compareTo(points.getLast().tenorYears()) >= 0) {
            return points.getLast().zeroRate();
        }

        int lo = 0;
        int hi = points.size() - 1;
        while (lo + 1 < hi) {
            int mid = (lo + hi) >>> 1;
            if (points.get(mid).tenorYears().compareTo(tYears) <= 0) {
                lo = mid;
            } else {
                hi = mid;
            }
        }

        TenorRate left = points.get(lo);
        TenorRate right = points.get(hi);
        BigDecimal span = right.tenorYears().subtract(left.tenorYears(), PrecisionMath.MC);
        BigDecimal weight = tYears.subtract(left.tenorYears(), PrecisionMath.MC).divide(span, PrecisionMath.MC);
        BigDecimal rateDiff = right.zeroRate().subtract(left.zeroRate(), PrecisionMath.MC);
        return left.zeroRate().add(rateDiff.multiply(weight, PrecisionMath.MC), PrecisionMath.MC);
    }

    /**
     * Computes discount factor DF(valuationDate -> targetDate) using ACT_365F curve tenors.
     */
    public BigDecimal discountFactor(LocalDate targetDate, BigDecimal creditSpreadDecimal) {
        Objects.requireNonNull(targetDate, "targetDate must not be null");
        if (targetDate.isBefore(valuationDate)) {
            throw new IllegalArgumentException(
                    "targetDate (" + targetDate + ") cannot precede curve valuationDate (" + valuationDate + ")");
        }
        BigDecimal tYears = CURVE_DAY_COUNT.yearFraction(valuationDate, targetDate);
        return discountFactor(tYears, creditSpreadDecimal);
    }

    /**
     * Computes forward discount factor DF(settlementDate -> paymentDate) = DF(val -> pay) / DF(val -> settlement),
     * ensuring consistent curve anchoring even when settlementDate > valuationDate.
     */
    public BigDecimal forwardDiscountFactor(
            LocalDate settlementDate,
            LocalDate paymentDate,
            BigDecimal creditSpreadDecimal
    ) {
        Objects.requireNonNull(settlementDate, "settlementDate must not be null");
        Objects.requireNonNull(paymentDate, "paymentDate must not be null");
        if (settlementDate.isBefore(valuationDate)) {
            throw new IllegalArgumentException(
                    "settlementDate (" + settlementDate + ") cannot precede curve valuationDate (" + valuationDate + ")");
        }
        if (!paymentDate.isAfter(settlementDate)) {
            return PrecisionMath.ONE;
        }
        BigDecimal dfPay = discountFactor(paymentDate, creditSpreadDecimal);
        if (settlementDate.equals(valuationDate)) {
            return dfPay;
        }
        BigDecimal dfSettle = discountFactor(settlementDate, creditSpreadDecimal);
        return dfPay.divide(dfSettle, PrecisionMath.MC);
    }

    /**
     * Computes discount factor DF(t) = (1 + r(t) + spread)^(-t) with annual compounding convention.
     */
    public BigDecimal discountFactor(BigDecimal tYears, BigDecimal creditSpreadDecimal) {
        if (tYears.compareTo(BigDecimal.ZERO) <= 0) {
            return PrecisionMath.ONE;
        }
        BigDecimal r = zeroRateAt(tYears).add(creditSpreadDecimal, PrecisionMath.MC);
        BigDecimal base = PrecisionMath.ONE.add(r, PrecisionMath.MC);
        if (base.compareTo(PrecisionMath.ZERO) <= 0) {
            throw new IllegalArgumentException("Effective discount rate <= -100%: " + r);
        }
        return PrecisionMath.pow(base, tYears.negate());
    }
}
