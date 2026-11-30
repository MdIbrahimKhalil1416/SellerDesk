package com.sellerdesk.returns.dto;

import com.sellerdesk.returns.model.ReturnKind;
import com.sellerdesk.returns.model.ReturnReason;
import com.sellerdesk.returns.model.ReturnSource;
import com.sellerdesk.returns.model.ReturnStatus;
import java.time.Instant;
import java.util.List;

/**
 * One return with everything the return page shows. Money in poisha.
 *
 * @param damagedValue   Σ damaged units × unit price (what the damage cost)
 * @param allowedActions what the current user may do now (status and permissions); for the buttons
 */
public record ReturnResponse(
        String id,
        String orderId,
        String orderNumber,
        Customer customer,
        String shipmentId,
        ReturnKind kind,
        ReturnSource source,
        ReturnStatus status,
        ReturnReason reason,
        List<Item> items,
        Long returnShippingLoss,
        long damagedValue,
        String notes,
        List<Action> allowedActions,
        Actor createdBy,
        Actor receivedBy,
        Instant receivedAt,
        Actor closedBy,
        Instant closedAt,
        long version,
        Instant createdAt,
        Instant updatedAt) {

    public enum Action {
        RECEIVE, CLOSE, EDIT
    }

    public record Customer(String id, String name, String phone) {
    }

    /**
     * The three condition counts are {@code null} until the return is received. {@code unitCost} only
     * with {@code REPORT_VIEW} and left out when unknown (docs/modules/PROFIT.md §3.4).
     */
    public record Item(String productId, String variantId, String sku, String productName, String variantName,
                       long unitPrice, int expectedQuantity, Integer restockableQuantity, Integer damagedQuantity,
                       Integer missingQuantity,
                       @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                       Long unitCost) {
    }

    public record Actor(String id, String name) {
    }
}
