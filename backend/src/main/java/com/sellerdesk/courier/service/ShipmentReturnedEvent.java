package com.sellerdesk.courier.service;

/**
 * A shipment became {@code RETURNED} (the courier brought the parcel back). Published inside the
 * courier event's transaction; {@code @TransactionalEventListener(AFTER_COMMIT)} listeners get it
 * only after that transaction committed (docs/modules/RETURNS.md §4).
 *
 * @param shopId       from our own shipment record, never from the webhook body
 * @param providerName display name of the courier, e.g. {@code Mock courier}
 */
public record ShipmentReturnedEvent(String shopId, String shipmentId, String orderId, String providerName) {
}
