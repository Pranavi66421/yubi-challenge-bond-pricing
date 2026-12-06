package com.yubi.pricing.engine;

import com.yubi.pricing.engine.model.DemandPoint;
import com.yubi.pricing.engine.model.ElasticityResult;
import com.yubi.pricing.engine.pricing.DemandElasticityEngine;
import com.yubi.pricing.engine.pricing.DemandElasticityEngine.ExtrapolationPolicy;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DemandElasticityTest {

    private final DemandElasticityEngine engine = new DemandElasticityEngine();

    @Test
    void elasticDemandRegimeDetectedCorrectly() {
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
        assertThat(res.revenueDelta()).isPositive();
        assertThat(res.extrapolated()).isFalse();
    }

    @Test
    void inelasticDemandRegimeDetectedCorrectly() {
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
        assertThat(res.revenueDelta()).isPositive();
    }

    @Test
    void duplicatePricesAndOutOfRangeExtrapolationHandledExplicitly() {
        List<DemandPoint> dupCurve = List.of(
                new DemandPoint(new BigDecimal("100.00"), new BigDecimal("1000")),
                new DemandPoint(new BigDecimal("100.00"), new BigDecimal("900"))
        );
        assertThatThrownBy(() -> engine.evaluate(
                "INE001DUP", dupCurve, new BigDecimal("100.00"), new BigDecimal("1.00"), BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class);

        List<DemandPoint> rangeCurve = List.of(
                new DemandPoint(new BigDecimal("95.00"), new BigDecimal("1200")),
                new DemandPoint(new BigDecimal("105.00"), new BigDecimal("800"))
        );
        // Default policy rejects out-of-range shocked price (106.00 > 105.00)
        assertThatThrownBy(() -> engine.evaluate(
                "INE001OOR", rangeCurve, new BigDecimal("100.00"), new BigDecimal("6.00"), BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class);

        // Explicit CLAMP_BOUNDARY communicates extrapolated=true
        ElasticityResult clamped = engine.evaluate(
                "INE001OOR", rangeCurve, new BigDecimal("100.00"), new BigDecimal("6.00"),
                BigDecimal.ONE, ExtrapolationPolicy.CLAMP_BOUNDARY);
        assertThat(clamped.extrapolated()).isTrue();
        assertThat(clamped.extrapolationPolicy()).isEqualTo("CLAMP_BOUNDARY");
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
