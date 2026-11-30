package com.sellerdesk.order.model;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;

/**
 * One line of an order, as a <b>snapshot</b> (docs/modules/ORDER.md §2): name, SKU and price are
 * copied when the item is added and never re-read from the product. Renaming or repricing the
 * product later does not change orders already taken.
 */
@Getter
@Setter
@NoArgsConstructor
@ToString
public class OrderItem {

    @Field(targetType = FieldType.OBJECT_ID)
    private String productId;

    @Field(targetType = FieldType.OBJECT_ID)
    private String variantId;

    private String sku;

    private String productName;

    private String variantName;

    /** Poisha. */
    private long unitPrice;

    private int quantity;

    /** {@code unitPrice × quantity}, poisha. */
    private long lineTotal;

    /**
     * Poisha: the variant's {@code costPrice} when the item was added (docs/modules/PROFIT.md §3), a
     * snapshot like {@link #unitPrice}. {@code null} = unknown: the variant had no cost price, or the
     * order is older than this field (then it is missing in MongoDB, which reads as {@code null}).
     * Never treated as 0.
     */
    private Long unitCost;

    /**
     * Set by the old {@code POST /orders/{id}/return}: was this item put back on the shelf?
     * {@code null} otherwise. Returns made through the Returns module keep the detail on the return.
     */
    private Boolean returnedRestocked;

    /**
     * Units that can still be returned (docs/modules/RETURNS.md §2): {@code quantity} at create and
     * on every PENDING edit, lowered by every return with a conditional {@code $inc}, so all returns
     * of an order together can never exceed what was sold. {@code null} on orders created before the
     * Returns module: then it means {@code quantity} (the field is set on the first return, see
     * {@code OrderQueryRepository#claimReturnable}).
     */
    private Integer returnableQuantity;

    /** {@link #returnableQuantity}, with old orders (field missing) counted as {@code quantity}. */
    public int effectiveReturnableQuantity() {
        return returnableQuantity != null ? returnableQuantity : quantity;
    }
}
