package com.sellerdesk.order.service;

import com.sellerdesk.order.model.OrderStatus;
import java.util.List;

/**
 * What the Returns module may read of an order (docs/modules/RETURNS.md §4). The order entity
 * itself never leaves the {@code order} module.
 *
 * @param orderNumber display form, {@code SD-1042}
 * @param number      the per-shop number alone ({@code 1042}), for search
 */
public record OrderForReturn(String orderId, String orderNumber, long number, OrderStatus status, String customerId,
                             String customerName, String customerPhone, List<Item> items) {

    /**
     * @param unitCost           the order item's cost snapshot; {@code null} = unknown
     * @param returnableQuantity units that can still be returned
     */
    public record Item(String productId, String variantId, String sku, String productName, String variantName,
                       long unitPrice, Long unitCost, int quantity, int returnableQuantity) {
    }

    public java.util.Optional<Item> item(String variantId) {
        return items.stream().filter(i -> i.variantId().equals(variantId)).findFirst();
    }
}
