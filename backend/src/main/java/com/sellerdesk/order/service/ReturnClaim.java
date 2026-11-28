package com.sellerdesk.order.service;

import com.sellerdesk.order.model.OrderStatus;

/**
 * Units of one order item taken for a return ({@link OrderService#applyReturnCreated}).
 *
 * @param field where to point a {@code RETURN_QUANTITY_EXCEEDED} error, e.g. {@code items[1].quantity}
 */
public record ReturnClaim(String variantId, int quantity, String field) {

    /**
     * What the claim did to the order.
     *
     * @param orderStatusBefore {@code SHIPPED} (the order is now {@code RETURNED}) or {@code DELIVERED}
     * @param firstReturn       nothing of this order had been returned before
     */
    public record Result(OrderStatus orderStatusBefore, boolean firstReturn) {
    }
}
