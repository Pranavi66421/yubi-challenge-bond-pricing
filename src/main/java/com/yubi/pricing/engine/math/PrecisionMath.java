package com.yubi.pricing.engine.math;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/**
 * Deterministic high-precision arithmetic utilities using IEEE 754R Decimal128 (34 digits)
 * and Banker's rounding (HALF_EVEN) to eliminate binary floating-point drift.
 */
public final class PrecisionMath {

    public static final MathContext MC = MathContext.DECIMAL128;
    public static final RoundingMode ROUNDING = RoundingMode.HALF_EVEN;
    public static final int PRICE_SCALE = 8;
    public static final int RATE_SCALE = 10;

    public static final BigDecimal ZERO = BigDecimal.ZERO;
    public static final BigDecimal ONE = BigDecimal.ONE;
    public static final BigDecimal TWO = BigDecimal.valueOf(2);
    public static final BigDecimal HALF = new BigDecimal("0.5");
    public static final BigDecimal HUNDRED = new BigDecimal("100");
    public static final BigDecimal TEN_THOUSAND = new BigDecimal("10000");

    private static final BigDecimal LN_2 = new BigDecimal("0.693147180559945309417232121458176568");
    private static final BigDecimal EPSILON = new BigDecimal("1E-28");
    private static final int MAX_SERIES_TERMS = 150;

    private PrecisionMath() {
    }

    public static BigDecimal divide(BigDecimal numerator, BigDecimal denominator) {
        if (denominator.compareTo(ZERO) == 0) {
            throw new ArithmeticException("Division by zero in financial calculation");
        }
        return numerator.divide(denominator, MC);
    }

    public static BigDecimal roundPrice(BigDecimal value) {
        return value.setScale(PRICE_SCALE, ROUNDING);
    }

    public static BigDecimal roundRate(BigDecimal value) {
        return value.setScale(RATE_SCALE, ROUNDING);
    }

    /**
     * Computes base^exponent for positive base and arbitrary BigDecimal exponent
     * using exp(exponent * ln(base)) in DECIMAL128 precision.
     */
    public static BigDecimal pow(BigDecimal base, BigDecimal exponent) {
        if (exponent.compareTo(ZERO) == 0) {
            return ONE;
        }
        if (base.compareTo(ZERO) <= 0) {
            throw new IllegalArgumentException("Base must be positive for fractional power: " + base);
        }
        if (base.compareTo(ONE) == 0) {
            return ONE;
        }
        if (exponent.compareTo(ONE) == 0) {
            return base;
        }
        // Fast exact path for small integer exponents
        if (exponent.stripTrailingZeros().scale() <= 0) {
            try {
                int intExp = exponent.intValueExact();
                if (intExp >= 0 && intExp <= 1000) {
                    return base.pow(intExp, MC);
                }
                if (intExp < 0 && intExp >= -1000) {
                    return ONE.divide(base.pow(-intExp, MC), MC);
                }
            } catch (ArithmeticException ignored) {
                // Fall through to exp/ln for large exponents
            }
        }
        return exp(exponent.multiply(ln(base), MC));
    }

    /**
     * Computes e^x via Taylor series after range reduction by k * ln(2).
     */
    public static BigDecimal exp(BigDecimal x) {
        if (x.compareTo(ZERO) == 0) {
            return ONE;
        }
        int k = x.divideToIntegralValue(LN_2, MC).intValueExact();
        BigDecimal r = x.subtract(LN_2.multiply(BigDecimal.valueOf(k), MC), MC);

        BigDecimal sum = ONE;
        BigDecimal term = ONE;
        for (int n = 1; n < MAX_SERIES_TERMS; n++) {
            term = term.multiply(r, MC).divide(BigDecimal.valueOf(n), MC);
            sum = sum.add(term, MC);
            if (term.abs().compareTo(EPSILON) < 0) {
                break;
            }
        }

        if (k == 0) {
            return sum;
        }
        BigDecimal twoPowK = TWO.pow(Math.abs(k), MC);
        return k > 0 ? sum.multiply(twoPowK, MC) : sum.divide(twoPowK, MC);
    }

    /**
     * Computes ln(x) for x > 0 using range reduction to [0.5, 2.0] and atanh series:
     * ln(x) = 2 * sum_{n=0..} (1/(2n+1)) * ((x-1)/(x+1))^(2n+1).
     */
    public static BigDecimal ln(BigDecimal x) {
        if (x.compareTo(ZERO) <= 0) {
            throw new IllegalArgumentException("ln(x) undefined for x <= 0: " + x);
        }
        if (x.compareTo(ONE) == 0) {
            return ZERO;
        }

        int k = 0;
        BigDecimal scaled = x;
        while (scaled.compareTo(TWO) > 0) {
            scaled = scaled.divide(TWO, MC);
            k++;
        }
        while (scaled.compareTo(HALF) < 0) {
            scaled = scaled.multiply(TWO, MC);
            k--;
        }

        BigDecimal y = scaled.subtract(ONE, MC).divide(scaled.add(ONE, MC), MC);
        BigDecimal ySquared = y.multiply(y, MC);
        BigDecimal term = y;
        BigDecimal sum = y;

        for (int n = 1; n < MAX_SERIES_TERMS; n++) {
            term = term.multiply(ySquared, MC);
            BigDecimal addend = term.divide(BigDecimal.valueOf(2L * n + 1L), MC);
            sum = sum.add(addend, MC);
            if (addend.abs().compareTo(EPSILON) < 0) {
                break;
            }
        }

        BigDecimal result = sum.multiply(TWO, MC);
        if (k != 0) {
            result = result.add(LN_2.multiply(BigDecimal.valueOf(k), MC), MC);
        }
        return result;
    }
}
