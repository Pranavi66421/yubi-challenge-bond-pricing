package com.yubi.pricing.engine.model;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Represents a single scheduled cash flow on a bond, including its notional
 * regular coupon reference period for ACT/ACT ICMA stub calculations.
 */
public record CashFlow(
        LocalDate paymentDate,
        LocalDate accrualStart,
        LocalDate accrualEnd,
        LocalDate refPeriodStart,
        LocalDate refPeriodEnd,
        BigDecimal couponAmount,
        BigDecimal principalAmount,
        BigDecimal totalAmount,
        BigDecimal yearFraction,
        BigDecimal remainingNotional
) {
}
