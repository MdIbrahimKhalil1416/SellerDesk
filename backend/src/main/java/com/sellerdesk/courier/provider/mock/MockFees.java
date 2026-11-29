package com.sellerdesk.courier.provider.mock;

import com.sellerdesk.common.model.DeliveryZone;

/**
 * The mock courier's charges (docs/modules/COD.md §2), deterministic so tests can predict every
 * number. Integers only: the COD fee is 1 % rounded half up with integer division, never a double.
 */
public final class MockFees {

    /** ৳60 inside Dhaka. */
    public static final long CHARGE_INSIDE_DHAKA = 6_000;
    /** ৳120 outside Dhaka. */
    public static final long CHARGE_OUTSIDE_DHAKA = 12_000;

    private MockFees() {
    }

    public static long courierCharge(DeliveryZone zone) {
        return zone == DeliveryZone.INSIDE_DHAKA ? CHARGE_INSIDE_DHAKA : CHARGE_OUTSIDE_DHAKA;
    }

    /** 1 % of the collected amount, rounded half up: {@code 125000 → 1250}, {@code 125050 → 1251}. */
    public static long codFee(long collectedPoisha) {
        return (collectedPoisha + 50) / 100;
    }

    /** The mock bills a return like a delivery. */
    public static long returnFee(DeliveryZone zone) {
        return courierCharge(zone);
    }
}
