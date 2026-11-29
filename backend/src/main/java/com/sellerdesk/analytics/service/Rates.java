package com.sellerdesk.analytics.service;

/**
 * Rates and averages in integers (docs/modules/ANALYTICS.md §1): no floating point for money or
 * percentages. A rate is in basis points (10000 = 100 %), rounded half up.
 */
public final class Rates {

    private Rates() {
    }

    /** {@code part / whole} in basis points; {@code null} when there is nothing to divide by. */
    public static Integer basisPoints(long part, long whole) {
        if (whole <= 0) {
            return null;
        }
        return (int) divideHalfUp(Math.multiplyExact(part, 10_000L), whole);
    }

    /** {@code a / b} rounded half up (for non-negative a, positive b); 0 when b is 0. */
    public static long divideHalfUp(long a, long b) {
        if (b == 0) {
            return 0;
        }
        return Math.floorDiv(Math.addExact(Math.multiplyExact(a, 2L), b), Math.multiplyExact(b, 2L));
    }
}
