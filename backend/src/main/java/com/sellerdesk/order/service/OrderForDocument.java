package com.sellerdesk.order.service;

import com.sellerdesk.common.model.Address;
import com.sellerdesk.order.model.OrderStatus;
import java.time.Instant;
import java.util.List;

/**
 * What the invoice module may read to print an order (docs/modules/INVOICE.md §5.1): the
 * snapshots exactly as stored, nothing recomputed. Read-only.
 *
 * @param orderNumber display number, {@code SD-1042}
 * @param courierName {@code null} until shipped
 * @param trackingId  {@code null} until shipped
 */
public record OrderForDocument(String id, String orderNumber, OrderStatus status, Instant createdAt,
                               String customerName, String customerPhone, Address address, List<Item> items,
                               long subtotal, long discount, long deliveryCharge, long total, long advancePaid,
                               long codAmount, String courierName, String trackingId) {

    /** One line, from the order item snapshot. Money in poisha. */
    public record Item(String productName, String variantName, String sku, int quantity, long unitPrice,
                       long lineTotal) {
    }
}
