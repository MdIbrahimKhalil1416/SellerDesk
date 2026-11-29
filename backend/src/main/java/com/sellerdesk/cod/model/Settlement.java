package com.sellerdesk.cod.model;

import com.sellerdesk.common.model.AuditableDocument;
import com.sellerdesk.courier.model.CourierCode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;

/**
 * One courier payout (docs/modules/COD.md §3): the shipments it covers (snapshots), what the
 * courier should pay, and what it did pay. All money is poisha; every total is computed by the
 * server ({@code SettlementMath}).
 *
 * <p><b>Saved as a whole only once</b> ({@code insert}); later changes are conditional updates on
 * the version. A shipment can be in only one settlement: the claim on the shipment is conditional,
 * and the unique multikey index on {@code items.shipmentId} is the last guard. A void settlement
 * moves its items to {@code voidedItems}, which takes it out of that index.
 */
@Getter
@Setter
@NoArgsConstructor
@ToString
@Document("cod_settlements")
@CompoundIndexes({
        @CompoundIndex(name = "shopId_number", def = "{'shopId': 1, 'number': 1}", unique = true),
        @CompoundIndex(name = "shopId_status_createdAt_id", def = "{'shopId': 1, 'status': 1, 'createdAt': -1, '_id': -1}"),
        @CompoundIndex(name = "shopId_provider_createdAt_id", def = "{'shopId': 1, 'provider': 1, 'createdAt': -1, '_id': -1}"),
        @CompoundIndex(name = "shopId_itemsShipmentId", def = "{'shopId': 1, 'items.shipmentId': 1}", unique = true,
                partialFilter = "{'items.shipmentId': {'$exists': true}}"),
        @CompoundIndex(name = "shopId_requestId", def = "{'shopId': 1, 'requestId': 1}", unique = true,
                partialFilter = "{'requestId': {'$exists': true}}")
})
public class Settlement extends AuditableDocument {

    @Id
    private String id;

    @Field(targetType = FieldType.OBJECT_ID)
    private String shopId;

    /** Per-shop sequence, shown as {@code STL-12}. */
    private long number;

    private CourierCode provider;

    /** Dhaka days, inclusive. Default: first / last {@code finishedAt} of the items. */
    private LocalDate periodFrom;

    private LocalDate periodTo;

    /** The courier's payout id or statement number. */
    private String providerReference;

    private List<SettlementItem> items = new ArrayList<>();

    /** {@code items.size()} at creation, so the list needs no items. */
    private int itemCount;

    /** Only for {@code VOID}: the items it held. */
    private List<SettlementItem> voidedItems;

    private long expectedAmount;

    private List<Payment> payments = new ArrayList<>();

    private long receivedAmount;

    /** {@code receivedAmount − expectedAmount}; negative = the courier paid less. */
    private long difference;

    private SettlementStatus status;

    private String disputeReason;

    private String voidReason;

    private String notes;

    /** Latest {@code receivedAt} of the payments. */
    private Instant receivedAt;

    private String requestId;

    @Field(targetType = FieldType.OBJECT_ID)
    private String createdBy;

    private String createdByName;

    @Version
    private Long version;

    public String displayNumber() {
        return "STL-" + number;
    }
}
