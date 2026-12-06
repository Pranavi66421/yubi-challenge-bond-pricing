package com.yubi.pricing.engine.model;

import com.yubi.pricing.engine.calendar.BusinessDayConvention;
import com.yubi.pricing.engine.daycount.DayCountConvention;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Immutable, validated bond term sheet capturing all contractual conventions.
 * Note on FLOATING bonds: when rateFixings is empty, referenceIndexRate + floatingSpreadBps
 * represents a static flat-index projection rather than a forward-curve model.
 */
public record BondTermSheet(
        String isin,
        BigDecimal faceValue,
        BigDecimal annualCouponRate,
        CouponType couponType,
        CouponFrequency frequency,
        DayCountConvention dayCount,
        BusinessDayConvention businessDayConvention,
        LocalDate issueDate,
        LocalDate maturityDate,
        LocalDate firstCouponDate,
        BigDecimal floatingSpreadBps,
        BigDecimal referenceIndexRate,
        BigDecimal creditSpreadBps,
        List<StepUpRule> stepUpRules,
        List<AmortizationRule> amortizationRules
) {
    public BondTermSheet {
        Objects.requireNonNull(isin, "isin must not be null");
        if (isin.isBlank()) {
            throw new IllegalArgumentException("isin must not be blank");
        }
        Objects.requireNonNull(faceValue, "faceValue must not be null");
        if (faceValue.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("faceValue must be positive");
        }
        Objects.requireNonNull(annualCouponRate, "annualCouponRate must not be null");
        if (annualCouponRate.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("annualCouponRate cannot be negative");
        }
        Objects.requireNonNull(couponType, "couponType must not be null");
        Objects.requireNonNull(frequency, "frequency must not be null");
        Objects.requireNonNull(dayCount, "dayCount must not be null");
        Objects.requireNonNull(businessDayConvention, "businessDayConvention must not be null");
        Objects.requireNonNull(issueDate, "issueDate must not be null");
        Objects.requireNonNull(maturityDate, "maturityDate must not be null");
        if (!maturityDate.isAfter(issueDate)) {
            throw new IllegalArgumentException("maturityDate must be strictly after issueDate");
        }
        if (firstCouponDate != null && (!firstCouponDate.isAfter(issueDate) || firstCouponDate.isAfter(maturityDate))) {
            throw new IllegalArgumentException("firstCouponDate must lie within (issueDate, maturityDate]");
        }
        if (couponType == CouponType.ZERO_COUPON && frequency != CouponFrequency.ZERO) {
            throw new IllegalArgumentException("ZERO_COUPON bond must use CouponFrequency.ZERO");
        }
        if (couponType != CouponType.ZERO_COUPON && frequency == CouponFrequency.ZERO) {
            throw new IllegalArgumentException("Coupon-bearing bond cannot use CouponFrequency.ZERO");
        }

        floatingSpreadBps = floatingSpreadBps == null ? BigDecimal.ZERO : floatingSpreadBps;
        referenceIndexRate = referenceIndexRate == null ? BigDecimal.ZERO : referenceIndexRate;
        creditSpreadBps = creditSpreadBps == null ? BigDecimal.ZERO : creditSpreadBps;
        stepUpRules = stepUpRules == null ? Collections.emptyList() : List.copyOf(stepUpRules);
        amortizationRules = amortizationRules == null ? Collections.emptyList() : List.copyOf(amortizationRules);

        for (StepUpRule rule : stepUpRules) {
            if (rule.effectiveDate().isBefore(issueDate) || !rule.effectiveDate().isBefore(maturityDate)) {
                throw new IllegalArgumentException(
                        "StepUpRule effectiveDate (" + rule.effectiveDate() + ") must lie within [issueDate, maturityDate)");
            }
        }

        if (couponType == CouponType.ZERO_COUPON && !amortizationRules.isEmpty()) {
            throw new IllegalArgumentException("ZERO_COUPON bond cannot have amortizationRules");
        }
        if (couponType == CouponType.AMORTIZING && amortizationRules.isEmpty()) {
            throw new IllegalArgumentException("AMORTIZING bond requires at least one AmortizationRule");
        }
        BigDecimal cumulativeAmort = BigDecimal.ZERO;
        for (AmortizationRule rule : amortizationRules) {
            if (!rule.paymentDate().isAfter(issueDate) || rule.paymentDate().isAfter(maturityDate)) {
                throw new IllegalArgumentException(
                        "AmortizationRule paymentDate (" + rule.paymentDate() + ") must lie within (issueDate, maturityDate]");
            }
            cumulativeAmort = cumulativeAmort.add(rule.principalFractionRepaid());
        }
        if (cumulativeAmort.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException(
                    "Cumulative amortization fraction (" + cumulativeAmort + ") exceeds 1.0");
        }
    }
}
