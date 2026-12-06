package com.yubi.pricing.engine.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Defines a coupon rate step-up effective on or after a given date.
 */
public record StepUpRule(LocalDate effectiveDate, BigDecimal newAnnualCouponRate) {
    public StepUpRule {
        Objects.requireNonNull(effectiveDate, "effectiveDate must not be null");
        Objects.requireNonNull(newAnnualCouponRate, "newAnnualCouponRate must not be null");
        if (newAnnualCouponRate.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("newAnnualCouponRate cannot be negative");
        }
    }
}
