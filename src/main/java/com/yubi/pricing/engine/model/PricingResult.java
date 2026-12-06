package com.yubi.pricing.engine.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Deterministic valuation and risk analytics output for a single bond.
 */
public record PricingResult(
        String isin,
        LocalDate settlementDate,
        BigDecimal dirtyPrice,
        BigDecimal cleanPrice,
        BigDecimal accruedInterest,
        BigDecimal yieldToMaturity,
        BigDecimal macaulayDuration,
        BigDecimal modifiedDuration,
        BigDecimal dv01,
        BigDecimal convexity,
        BigDecimal totalCashFlowsRemaining,
        List<CashFlow> schedule
) {
}
