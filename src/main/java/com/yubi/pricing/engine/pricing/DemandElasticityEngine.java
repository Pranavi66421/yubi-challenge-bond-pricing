package com.yubi.pricing.engine.pricing;

import com.yubi.pricing.engine.math.PrecisionMath;
import com.yubi.pricing.engine.model.DemandPoint;
import com.yubi.pricing.engine.model.ElasticityResult;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Computes institutional & HNI price elasticity of demand for fixed-income order books:
 * arc elasticity, point elasticity, yield-spread sensitivity, and revenue impact.
 */
public final class DemandElasticityEngine {

    private static final BigDecimal TWO = BigDecimal.valueOf(2);

    /**
     * Evaluates price elasticity of demand given an empirical/quoted demand curve
     * and a price shock (e.g., -1.00 or +0.50 clean price units) with corresponding yield shift in bps.
     */
    public ElasticityResult evaluate(
            String isin,
            List<DemandPoint> demandCurve,
            BigDecimal baseCleanPrice,
            BigDecimal priceShock,
            BigDecimal yieldShockBps
    ) {
        Objects.requireNonNull(isin, "isin must not be null");
        if (demandCurve == null || demandCurve.size() < 2) {
            throw new IllegalArgumentException("demandCurve requires at least 2 points");
        }
        Objects.requireNonNull(baseCleanPrice, "baseCleanPrice must not be null");
        Objects.requireNonNull(priceShock, "priceShock must not be null");
        Objects.requireNonNull(yieldShockBps, "yieldShockBps must not be null");
        if (priceShock.compareTo(PrecisionMath.ZERO) == 0) {
            throw new IllegalArgumentException("priceShock must be non-zero");
        }

        BigDecimal shockedCleanPrice = baseCleanPrice.add(priceShock, PrecisionMath.MC);
        if (shockedCleanPrice.compareTo(PrecisionMath.ZERO) <= 0) {
            throw new IllegalArgumentException("shockedCleanPrice must remain positive");
        }

        List<DemandPoint> sorted = demandCurve.stream()
                .sorted(Comparator.comparing(DemandPoint::cleanPrice))
                .toList();

        BigDecimal qBase = interpolateQuantity(sorted, baseCleanPrice);
        BigDecimal qShocked = interpolateQuantity(sorted, shockedCleanPrice);

        BigDecimal qMid = qBase.add(qShocked, PrecisionMath.MC).divide(TWO, PrecisionMath.MC);
        BigDecimal pMid = baseCleanPrice.add(shockedCleanPrice, PrecisionMath.MC).divide(TWO, PrecisionMath.MC);

        BigDecimal arcElasticity = PrecisionMath.ZERO;
        BigDecimal pointElasticity = PrecisionMath.ZERO;
        BigDecimal yieldElasticity = PrecisionMath.ZERO;

        if (qMid.compareTo(PrecisionMath.ZERO) > 0) {
            BigDecimal pctDeltaQ = qShocked.subtract(qBase, PrecisionMath.MC).divide(qMid, PrecisionMath.MC);
            BigDecimal pctDeltaP = shockedCleanPrice.subtract(baseCleanPrice, PrecisionMath.MC).divide(pMid, PrecisionMath.MC);
            arcElasticity = pctDeltaQ.divide(pctDeltaP, PrecisionMath.MC);
        }

        if (qBase.compareTo(PrecisionMath.ZERO) > 0) {
            BigDecimal dqDp = qShocked.subtract(qBase, PrecisionMath.MC)
                    .divide(shockedCleanPrice.subtract(baseCleanPrice, PrecisionMath.MC), PrecisionMath.MC);
            pointElasticity = dqDp.multiply(baseCleanPrice.divide(qBase, PrecisionMath.MC), PrecisionMath.MC);

            if (yieldShockBps.compareTo(PrecisionMath.ZERO) != 0) {
                BigDecimal pctDeltaQBase = qShocked.subtract(qBase, PrecisionMath.MC).divide(qBase, PrecisionMath.MC);
                yieldElasticity = pctDeltaQBase.divide(yieldShockBps, PrecisionMath.MC);
            }
        }

        BigDecimal baseRevenue = baseCleanPrice.multiply(qBase, PrecisionMath.MC);
        BigDecimal shockedRevenue = shockedCleanPrice.multiply(qShocked, PrecisionMath.MC);
        BigDecimal revenueDelta = shockedRevenue.subtract(baseRevenue, PrecisionMath.MC);

        BigDecimal absElasticity = arcElasticity.abs();
        String regime;
        int cmp = absElasticity.compareTo(PrecisionMath.ONE);
        if (cmp > 0) {
            regime = "ELASTIC";
        } else if (cmp == 0) {
            regime = "UNIT_ELASTIC";
        } else {
            regime = "INELASTIC";
        }

        return new ElasticityResult(
                isin,
                PrecisionMath.roundPrice(baseCleanPrice),
                PrecisionMath.roundPrice(shockedCleanPrice),
                PrecisionMath.roundPrice(qBase),
                PrecisionMath.roundPrice(qShocked),
                PrecisionMath.roundRate(arcElasticity),
                PrecisionMath.roundRate(pointElasticity),
                PrecisionMath.roundRate(yieldElasticity),
                PrecisionMath.roundPrice(revenueDelta),
                regime
        );
    }

    private BigDecimal interpolateQuantity(List<DemandPoint> sorted, BigDecimal price) {
        if (price.compareTo(sorted.getFirst().cleanPrice()) <= 0) {
            return sorted.getFirst().quantity();
        }
        if (price.compareTo(sorted.getLast().cleanPrice()) >= 0) {
            return sorted.getLast().quantity();
        }
        for (int i = 0; i < sorted.size() - 1; i++) {
            DemandPoint left = sorted.get(i);
            DemandPoint right = sorted.get(i + 1);
            if (price.compareTo(left.cleanPrice()) >= 0 && price.compareTo(right.cleanPrice()) <= 0) {
                BigDecimal span = right.cleanPrice().subtract(left.cleanPrice(), PrecisionMath.MC);
                if (span.compareTo(PrecisionMath.ZERO) == 0) {
                    return left.quantity();
                }
                BigDecimal weight = price.subtract(left.cleanPrice(), PrecisionMath.MC).divide(span, PrecisionMath.MC);
                BigDecimal qDiff = right.quantity().subtract(left.quantity(), PrecisionMath.MC);
                return left.quantity().add(qDiff.multiply(weight, PrecisionMath.MC), PrecisionMath.MC);
            }
        }
        return sorted.getLast().quantity();
    }
}
