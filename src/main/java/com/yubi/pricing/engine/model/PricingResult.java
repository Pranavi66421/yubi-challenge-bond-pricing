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
        YtmConvergenceStatus ytmStatus,
        BigDecimal macaulayDuration,
        BigDecimal modifiedDuration,
        BigDecimal dv01,
        BigDecimal convexity,
        BigDecimal totalCashFlowsRemaining,
        List<CashFlow> schedule
) {
    public enum YtmConvergenceStatus {
        CONVERGED_NEWTON,
        CONVERGED_BISECTION,
        NOT_APPLICABLE_NO_CASHFLOWS
    }
}
