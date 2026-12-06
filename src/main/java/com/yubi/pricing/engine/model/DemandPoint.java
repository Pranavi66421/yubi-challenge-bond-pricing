package com.yubi.pricing.engine.model;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Represents a point on an institutional/HNI bond demand curve: (price -> demanded quantity).
 */
public record DemandPoint(BigDecimal cleanPrice, BigDecimal quantity) {
    public DemandPoint {
        Objects.requireNonNull(cleanPrice, "cleanPrice must not be null");
        Objects.requireNonNull(quantity, "quantity must not be null");
        if (cleanPrice.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("cleanPrice must be positive");
        }
        if (quantity.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("quantity cannot be negative");
        }
    }
}
