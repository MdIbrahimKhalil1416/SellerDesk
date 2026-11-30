package com.sellerdesk.returns.model;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;

/**
 * One variant of a return. Product data is a <b>snapshot</b> copied from the order item, so the
 * return shows what was sold even if the product is renamed or archived later.
 *
 * <p>The three condition counts are set when the return is received;
 * {@code restockable + damaged + missing = expected}.
 */
@Getter
@Setter
@NoArgsConstructor
@ToString
public class ReturnItem {

    @Field(targetType = FieldType.OBJECT_ID)
    private String productId;

    @Field(targetType = FieldType.OBJECT_ID)
    private String variantId;

    private String sku;

    private String productName;

    private String variantName;

    /** Poisha, snapshot (shows what a damaged unit was worth). */
    private long unitPrice;

    /**
     * Poisha, copied from the order item's cost snapshot when the return is created
     * (docs/modules/PROFIT.md §3.2). {@code null} = unknown (also on returns older than this field).
     */
    private Long unitCost;

    /** Units coming back; taken from the order item's {@code returnableQuantity} at create. */
    private int expectedQuantity;

    /** Back on the shelf ({@code RETURN} movement). */
    private Integer restockableQuantity;

    /** Recorded, never restocked. */
    private Integer damagedQuantity;

    /** Not in the parcel; not restocked, still counted as returned (the seller claims them from the courier). */
    private Integer missingQuantity;

    public ReturnItem copy() {
        ReturnItem c = new ReturnItem();
        c.productId = productId;
        c.variantId = variantId;
        c.sku = sku;
        c.productName = productName;
        c.variantName = variantName;
        c.unitPrice = unitPrice;
        c.unitCost = unitCost;
        c.expectedQuantity = expectedQuantity;
        c.restockableQuantity = restockableQuantity;
        c.damagedQuantity = damagedQuantity;
        c.missingQuantity = missingQuantity;
        return c;
    }
}
