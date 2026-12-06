package com.yubi.pricing.engine.model;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Represents a single scheduled cash flow on a bond.
 */
public record CashFlow(
        LocalDate paymentDate,
        LocalDate accrualStart,
        LocalDate accrualEnd,
        BigDecimal couponAmount,
        BigDecimal principalAmount,
        BigDecimal totalAmount,
        BigDecimal yearFraction,
        BigDecimal remainingNotional
) {
}
