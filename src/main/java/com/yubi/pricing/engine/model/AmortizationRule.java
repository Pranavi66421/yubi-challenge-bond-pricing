package com.yubi.pricing.engine.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Defines a scheduled principal amortization event (fraction of original face value repaid).
 */
public record AmortizationRule(LocalDate paymentDate, BigDecimal principalFractionRepaid) {
    public AmortizationRule {
        Objects.requireNonNull(paymentDate, "paymentDate must not be null");
        Objects.requireNonNull(principalFractionRepaid, "principalFractionRepaid must not be null");
        if (principalFractionRepaid.compareTo(BigDecimal.ZERO) <= 0
                || principalFractionRepaid.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("principalFractionRepaid must be in (0, 1]");
        }
    }
}
