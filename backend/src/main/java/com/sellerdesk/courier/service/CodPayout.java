package com.sellerdesk.courier.service;

import com.sellerdesk.courier.model.ShipmentStatus;

/**
 * The expected courier payout of one finished shipment (docs/modules/COD.md §2). Pure integer
 * arithmetic on poisha; {@code Math.*Exact} so an impossible overflow fails loudly instead of
 * wrapping around.
 *
 * <pre>
 * DELIVERED: collected − courierCharge − codFee      (collected missing → the COD amount)
 * RETURNED : − returnFee
 * </pre>
 */
public final class CodPayout {

    private CodPayout() {
    }

    /** @return the signed payout, or {@code null} if a needed fee is unknown or the status is not final */
    public static Long expected(ShipmentStatus status, long codAmount, Long collectedAmount, Long courierCharge,
                                Long codFee, Long returnFee) {
        if (status == ShipmentStatus.DELIVERED) {
            if (courierCharge == null || codFee == null) {
                return null;
            }
            long collected = collectedAmount != null ? collectedAmount : codAmount;
            return Math.subtractExact(Math.subtractExact(collected, courierCharge), codFee);
        }
        if (status == ShipmentStatus.RETURNED) {
            return returnFee == null ? null : Math.negateExact(returnFee);
        }
        return null;
    }
}
