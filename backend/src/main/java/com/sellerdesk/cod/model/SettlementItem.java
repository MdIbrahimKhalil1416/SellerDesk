package com.sellerdesk.cod.model;

import com.sellerdesk.courier.model.ShipmentStatus;
import java.time.Instant;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;

/**
 * One shipment of a settlement, as a <b>snapshot</b> of its amounts when the settlement was made
 * (docs/modules/COD.md §3). Later changes to the shipment never change the settlement. Poisha.
 *
 * @param outcome        {@code DELIVERED} (adds to the payout) or {@code RETURNED} (a deduction)
 * @param expectedPayout signed
 */
public record SettlementItem(
        @Field(targetType = FieldType.OBJECT_ID) String shipmentId,
        @Field(targetType = FieldType.OBJECT_ID) String orderId,
        String orderNumber,
        String trackingCode,
        ShipmentStatus outcome,
        long codAmount,
        Long collectedAmount,
        Long courierCharge,
        Long codFee,
        Long returnFee,
        long expectedPayout,
        Instant finishedAt) {
}
