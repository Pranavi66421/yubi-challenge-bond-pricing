package com.yubi.pricing.engine.model;

import java.math.BigDecimal;

/**
 * Price elasticity of demand analytics for bond issuance / secondary market order sizing.
 */
public record ElasticityResult(
        String isin,
        BigDecimal baseCleanPrice,
        BigDecimal shockedCleanPrice,
        BigDecimal baseQuantity,
        BigDecimal shockedQuantity,
        BigDecimal arcPriceElasticity,
        BigDecimal pointPriceElasticity,
        BigDecimal yieldSpreadElasticity,
        BigDecimal revenueDelta,
        String elasticityRegime
) {
}
