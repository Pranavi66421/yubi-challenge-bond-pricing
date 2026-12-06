package com.yubi.pricing.engine.daycount;

import com.yubi.pricing.engine.math.PrecisionMath;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Year;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * Standard fixed-income day-count fraction conventions.
 * ACT_ACT_ICMA strictly requires a valid reference coupon period and frequency.
 */
public enum DayCountConvention {

    ACT_360,
    ACT_365F,
    ACT_ACT_ISDA,
    ACT_ACT_ICMA,
    THIRTY_360_US,
    THIRTY_E_360;

    private static final BigDecimal DAYS_360 = BigDecimal.valueOf(360);
    private static final BigDecimal DAYS_365 = BigDecimal.valueOf(365);
    private static final BigDecimal DAYS_366 = BigDecimal.valueOf(366);

    public BigDecimal yearFraction(LocalDate start, LocalDate end) {
        if (this == ACT_ACT_ICMA) {
            throw new IllegalArgumentException(
                    "ACT_ACT_ICMA requires explicit reference period (refPeriodStart, refPeriodEnd, frequencyPerYear)");
        }
        return yearFraction(start, end, start, end, 1);
    }

    public BigDecimal yearFraction(
            LocalDate start,
            LocalDate end,
            LocalDate refPeriodStart,
            LocalDate refPeriodEnd,
            int frequencyPerYear
    ) {
        Objects.requireNonNull(start, "start date must not be null");
        Objects.requireNonNull(end, "end date must not be null");
        if (end.isBefore(start)) {
            throw new IllegalArgumentException("end date (" + end + ") cannot be before start date (" + start + ")");
        }
        if (start.equals(end)) {
            return PrecisionMath.ZERO;
        }

        return switch (this) {
            case ACT_360 -> BigDecimal.valueOf(ChronoUnit.DAYS.between(start, end))
                    .divide(DAYS_360, PrecisionMath.MC);
            case ACT_365F -> BigDecimal.valueOf(ChronoUnit.DAYS.between(start, end))
                    .divide(DAYS_365, PrecisionMath.MC);
            case ACT_ACT_ISDA -> computeActActIsda(start, end);
            case ACT_ACT_ICMA -> computeActActIcma(start, end, refPeriodStart, refPeriodEnd, frequencyPerYear);
            case THIRTY_360_US -> computeThirty360Us(start, end);
            case THIRTY_E_360 -> computeThirtyE360(start, end);
        };
    }

    private static BigDecimal computeActActIsda(LocalDate start, LocalDate end) {
        int startYear = start.getYear();
        int endYear = end.getYear();
        if (startYear == endYear) {
            BigDecimal denom = Year.isLeap(startYear) ? DAYS_366 : DAYS_365;
            return BigDecimal.valueOf(ChronoUnit.DAYS.between(start, end)).divide(denom, PrecisionMath.MC);
        }

        BigDecimal total = PrecisionMath.ZERO;
        LocalDate cursor = start;
        for (int year = startYear; year <= endYear; year++) {
            LocalDate nextBoundary = (year == endYear) ? end : LocalDate.of(year + 1, 1, 1);
            long days = ChronoUnit.DAYS.between(cursor, nextBoundary);
            BigDecimal denom = Year.isLeap(year) ? DAYS_366 : DAYS_365;
            total = total.add(BigDecimal.valueOf(days).divide(denom, PrecisionMath.MC), PrecisionMath.MC);
            cursor = nextBoundary;
        }
        return total;
    }

    private static BigDecimal computeActActIcma(
            LocalDate start,
            LocalDate end,
            LocalDate refStart,
            LocalDate refEnd,
            int frequencyPerYear
    ) {
        if (refStart == null || refEnd == null) {
            throw new IllegalArgumentException("ACT_ACT_ICMA requires non-null refPeriodStart and refPeriodEnd");
        }
        if (!refEnd.isAfter(refStart)) {
            throw new IllegalArgumentException("ACT_ACT_ICMA requires refPeriodEnd strictly after refPeriodStart");
        }
        if (frequencyPerYear <= 0) {
            throw new IllegalArgumentException("ACT_ACT_ICMA requires positive frequencyPerYear, got: " + frequencyPerYear);
        }
        long actualDays = ChronoUnit.DAYS.between(start, end);
        long refDays = ChronoUnit.DAYS.between(refStart, refEnd);
        BigDecimal denom = BigDecimal.valueOf(refDays).multiply(BigDecimal.valueOf(frequencyPerYear), PrecisionMath.MC);
        return BigDecimal.valueOf(actualDays).divide(denom, PrecisionMath.MC);
    }

    private static BigDecimal computeThirty360Us(LocalDate start, LocalDate end) {
        int d1 = start.getDayOfMonth();
        int d2 = end.getDayOfMonth();
        if (d1 == 31) {
            d1 = 30;
        }
        if (d2 == 31 && d1 == 30) {
            d2 = 30;
        }
        long dayCount = 360L * (end.getYear() - start.getYear())
                + 30L * (end.getMonthValue() - start.getMonthValue())
                + (d2 - d1);
        return BigDecimal.valueOf(dayCount).divide(DAYS_360, PrecisionMath.MC);
    }

    private static BigDecimal computeThirtyE360(LocalDate start, LocalDate end) {
        int d1 = Math.min(start.getDayOfMonth(), 30);
        int d2 = Math.min(end.getDayOfMonth(), 30);
        long dayCount = 360L * (end.getYear() - start.getYear())
                + 30L * (end.getMonthValue() - start.getMonthValue())
                + (d2 - d1);
        return BigDecimal.valueOf(dayCount).divide(DAYS_360, PrecisionMath.MC);
    }
}
