package com.sellerdesk.cod.service;

import com.sellerdesk.cod.model.Payment;
import com.sellerdesk.cod.model.SettlementItem;
import com.sellerdesk.cod.model.SettlementStatus;
import java.util.Collection;

/**
 * The settlement arithmetic in one place (docs/modules/COD.md §2, §4). Pure functions on
 * {@code long} poisha: no floating point anywhere, and {@code Math.addExact} so an impossible
 * overflow fails instead of silently wrapping around. The server always recomputes these; the
 * client never sends them.
 */
public final class SettlementMath {

    public static final int MAX_ITEMS = 500;
    public static final int MAX_PAYMENTS = 20;
    /** ৳1 crore in poisha: far above any courier payout, catches typos. */
    public static final long MAX_PAYMENT = 1_000_000_000L;
    /** ৳10 lakh in poisha, the order money cap. */
    public static final long MAX_FEE = 100_000_000L;

    private SettlementMath() {
    }

    /** Σ expected payouts of the items (signed). */
    public static long expected(Collection<SettlementItem> items) {
        long sum = 0;
        for (SettlementItem item : items) {
            sum = Math.addExact(sum, item.expectedPayout());
        }
        return sum;
    }

    /** Σ payment amounts. */
    public static long received(Collection<Payment> payments) {
        long sum = 0;
        for (Payment p : payments) {
            sum = Math.addExact(sum, p.amount());
        }
        return sum;
    }

    /** {@code received − expected}: negative = the courier paid less, positive = it paid more. */
    public static long difference(long received, long expected) {
        return Math.subtractExact(received, expected);
    }

    /**
     * The status the amounts say: no payment → {@code PENDING}; less than expected →
     * {@code PARTIAL}; at least expected → {@code SETTLED} (more shows as a positive difference).
     */
    public static SettlementStatus statusFromAmounts(boolean anyPayment, long received, long expected) {
        if (!anyPayment) {
            return SettlementStatus.PENDING;
        }
        return received < expected ? SettlementStatus.PARTIAL : SettlementStatus.SETTLED;
    }
}
