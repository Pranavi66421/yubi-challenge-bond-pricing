package com.yubi.pricing.engine;

import com.yubi.pricing.engine.model.DemandPoint;
import com.yubi.pricing.engine.model.ElasticityResult;
import com.yubi.pricing.engine.pricing.DemandElasticityEngine;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DemandElasticityTest {

    private final DemandElasticityEngine engine = new DemandElasticityEngine();

    @Test
    void elasticDemandRegimeDetectedCorrectly() {
        // Steep quantity drop as price rises -> |E| > 1
        List<DemandPoint> curve = List.of(
                new DemandPoint(new BigDecimal("95.00"), new BigDecimal("2000")),
                new DemandPoint(new BigDecimal("100.00"), new BigDecimal("1000")),
                new DemandPoint(new BigDecimal("105.00"), new BigDecimal("400"))
        );

        ElasticityResult res = engine.evaluate(
                "INE001ELAS1",
                curve,
                new BigDecimal("100.00"),
                new BigDecimal("-5.00"),
                new BigDecimal("25.0")
        );

        assertThat(res.elasticityRegime()).isEqualTo("ELASTIC");
        assertThat(res.arcPriceElasticity().doubleValue()).isLessThan(-1.0);
        assertThat(res.revenueDelta()).isPositive(); // cutting price increases total revenue in elastic regime
    }

    @Test
    void inelasticDemandRegimeDetectedCorrectly() {
        // Mild quantity change as price rises -> |E| < 1
        List<DemandPoint> curve = List.of(
                new DemandPoint(new BigDecimal("95.00"), new BigDecimal("1020")),
                new DemandPoint(new BigDecimal("100.00"), new BigDecimal("1000")),
                new DemandPoint(new BigDecimal("105.00"), new BigDecimal("980"))
        );

        ElasticityResult res = engine.evaluate(
                "INE001INEL1",
                curve,
                new BigDecimal("100.00"),
                new BigDecimal("5.00"),
                new BigDecimal("-25.0")
        );

        assertThat(res.elasticityRegime()).isEqualTo("INELASTIC");
        assertThat(res.arcPriceElasticity().abs().doubleValue()).isLessThan(1.0);
        assertThat(res.revenueDelta()).isPositive(); // raising price increases total revenue in inelastic regime
    }

    @Test
    void zeroPriceShockThrows() {
        List<DemandPoint> curve = List.of(
                new DemandPoint(new BigDecimal("95.00"), new BigDecimal("1000")),
                new DemandPoint(new BigDecimal("105.00"), new BigDecimal("800"))
        );
        assertThatThrownBy(() -> engine.evaluate(
                "INE001ERR", curve, new BigDecimal("100.00"), BigDecimal.ZERO, BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
