package com.yubi.pricing.engine.model;

import java.math.BigDecimal;

/**
 * Price elasticity of demand analytics for bond issuance / secondary market order sizing.
 * Sign convention: standard downward-sloping demand yields negative arc/point price elasticity.
 * yieldSemiElasticityPerBp = (%DeltaQ) / (yieldShockBps), i.e., fractional quantity change per +1 bp yield shift.
 */
public record ElasticityResult(
        String isin,
        BigDecimal baseCleanPrice,
        BigDecimal shockedCleanPrice,
        BigDecimal baseQuantity,
        BigDecimal shockedQuantity,
        BigDecimal arcPriceElasticity,
        BigDecimal pointPriceElasticity,
        BigDecimal yieldSemiElasticityPerBp,
        BigDecimal revenueDelta,
        String elasticityRegime,
        boolean extrapolated,
        String extrapolationPolicy
) {
}
