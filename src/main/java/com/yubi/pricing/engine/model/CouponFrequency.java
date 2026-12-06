package com.yubi.pricing.engine.model;

/**
 * Coupon payment frequencies per year.
 */
public enum CouponFrequency {
    ANNUAL(1, 12),
    SEMI_ANNUAL(2, 6),
    QUARTERLY(4, 3),
    MONTHLY(12, 1),
    ZERO(0, 0);

    private final int paymentsPerYear;
    private final int monthsBetweenPayments;

    CouponFrequency(int paymentsPerYear, int monthsBetweenPayments) {
        this.paymentsPerYear = paymentsPerYear;
        this.monthsBetweenPayments = monthsBetweenPayments;
    }

    public int getPaymentsPerYear() {
        return paymentsPerYear;
    }

    public int getMonthsBetweenPayments() {
        return monthsBetweenPayments;
    }
}
