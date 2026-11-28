package com.sellerdesk.order.service;

import java.util.Map;

/**
 * Lets the old {@code POST /orders/{id}/return} go through the Returns module, so there is only
 * one way to put returned units back on the shelf (docs/modules/RETURNS.md §5).
 *
 * <p>Defined here, implemented by the {@code returns} module, so {@code order} never depends on
 * {@code returns} (same pattern as {@link ShipmentGuard}).
 */
public interface ReturnHandler {

    /**
     * Every remaining unit of a {@code SHIPPED} order comes back and is received at once, in one
     * transaction: the order becomes {@code RETURNED}, a {@code RECEIVED} return is stored, and
     * restockable units get a {@code RETURN} movement.
     *
     * @param restock variant id → back on the shelf? (missing = yes; {@code false} = damaged)
     */
    void returnWholeOrder(String orderId, String reason, Map<String, Boolean> restock);
}
