package com.sellerdesk.courier.model;

import com.sellerdesk.common.model.AuditableDocument;
import java.time.Instant;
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
 * One courier booking of an order (docs/modules/COURIER.md §3). A failed or cancelled booking
 * stays as history; sending again creates a new document.
 *
 * <p>Inserted once; every later change is a conditional update in {@code ShipmentQueryRepository}
 * that states the status it expects, like orders.
 *
 * <p>Indexes 1–3 start with {@code shopId}. Indexes 4–6 are the <b>documented exception</b>
 * (docs/SCHEMA.md §10): a webhook arrives without a tenant (only provider + consignment id are
 * known), and the reconciler / tracking sweep are jobs for all shops. Only
 * {@code ShipmentRoutingRepository} uses them.
 */
@Getter
@Setter
@NoArgsConstructor
@ToString
@Document("shipments")
@CompoundIndexes({
        @CompoundIndex(name = "shopId_orderId_createdAt", def = "{'shopId': 1, 'orderId': 1, 'createdAt': -1}"),
        // At most one active shipment per order: two "Send" clicks at once cannot book two parcels.
        @CompoundIndex(name = "shopId_orderId_active", def = "{'shopId': 1, 'orderId': 1}", unique = true,
                partialFilter = "{'active': true}"),
        @CompoundIndex(name = "shopId_status_updatedAt", def = "{'shopId': 1, 'status': 1, 'updatedAt': -1}"),
        // Cross-shop (webhook routing): a consignment id is unique per provider.
        @CompoundIndex(name = "provider_consignmentId", def = "{'provider': 1, 'consignmentId': 1}", unique = true,
                partialFilter = "{'consignmentId': {'$exists': true}}"),
        // Cross-shop (booking reconciler).
        @CompoundIndex(name = "status_nextAttemptAt", def = "{'status': 1, 'nextAttemptAt': 1}",
                partialFilter = "{'status': 'BOOKING'}"),
        // Cross-shop (tracking sweep for lost webhooks).
        @CompoundIndex(name = "active_lastEventAt", def = "{'active': 1, 'lastEventAt': 1}",
                partialFilter = "{'active': true}"),
        // Cross-shop (returns sweep: RETURNED shipments without a return, docs/modules/RETURNS.md §4).
        @CompoundIndex(name = "status_updatedAt_returned", def = "{'status': 1, 'updatedAt': 1}",
                partialFilter = "{'status': 'RETURNED'}"),
        // COD: finished shipments not yet in a settlement (docs/modules/COD.md §3, index #6).
        // Analytics: every finished shipment in a date range (docs/modules/ANALYTICS.md §2.7).
        @CompoundIndex(name = "shopId_finishedAt", def = "{'shopId': 1, 'finishedAt': 1}",
                partialFilter = "{'finishedAt': {'$exists': true}}"),
        @CompoundIndex(name = "shopId_provider_settlementState_finishedAt",
                def = "{'shopId': 1, 'provider': 1, 'settlementState': 1, 'finishedAt': -1}",
                partialFilter = "{'settlementState': 'OPEN'}")
})
public class Shipment extends AuditableDocument {

    public static final int MAX_EVENTS = 100;

    @Id
    private String id;

    @Field(targetType = FieldType.OBJECT_ID)
    private String shopId;

    @Field(targetType = FieldType.OBJECT_ID)
    private String orderId;

    /** Display snapshot, {@code SD-1042}. */
    private String orderNumber;

    private CourierCode provider;

    /** Our reference sent to the courier = {@code _id} as hex: unique, never reused, same on every retry. */
    private String merchantRef;

    private String consignmentId;

    private String trackingCode;

    private ShipmentStatus status;

    /** Mirrors {@code status.active()}; set in the same update, exists for the partial indexes. */
    private boolean active;

    /** Poisha, copy of the order's {@code codAmount} at booking. */
    private long codAmount;

    private Long collectedAmount;

    private Boolean codMismatch;

    /**
     * Before the COD module: the one fee the courier reported. Read only as a fallback for old
     * documents ({@link #effectiveCourierCharge}, {@link #effectiveReturnFee}); never written again.
     */
    private Long courierFee;

    // ---- COD (docs/modules/COD.md §2), all poisha ----------------------------------------

    /** Delivery charge the courier keeps; set on DELIVERED. */
    private Long courierCharge;

    /** The courier's commission on the cash collected; set on DELIVERED. */
    private Long codFee;

    /** Charge for bringing the parcel back; set on RETURNED. */
    private Long returnFee;

    /**
     * Signed: what this shipment adds to the courier's payout. DELIVERED:
     * {@code collected − courierCharge − codFee}; RETURNED: {@code −returnFee}. {@code null} while a
     * needed fee is unknown.
     */
    private Long expectedPayout;

    /** When the courier reported DELIVERED / RETURNED. */
    private Instant finishedAt;

    /** {@code OPEN}: ready for a settlement; {@code IN_SETTLEMENT}: in one. Missing: not ready. */
    private SettlementState settlementState;

    /** The settlement this shipment is in; its money fields are locked then. */
    @Field(targetType = FieldType.OBJECT_ID)
    private String settlementId;

    private Recipient recipient;

    private String note;

    /** Units in the parcel (sum of item quantities), sent with every booking call. */
    private int itemCount;

    private int bookingAttempts;

    private Instant nextAttemptAt;

    private String failureReason;

    private Boolean needsManualCheck;

    private String cancelReason;

    /** Last courier event or successful poll; drives the tracking sweep. */
    private Instant lastEventAt;

    /** Last call to the provider's track API (the track endpoint calls it at most once per 60 s). */
    private Instant lastTrackedAt;

    private List<ShipmentEvent> events = new ArrayList<>();

    @Field(targetType = FieldType.OBJECT_ID)
    private String createdBy;

    private String createdByName;

    @Version
    private Long version;

    /** Delivery charge, with documents from before the COD module read from {@code courierFee}. */
    public Long effectiveCourierCharge() {
        return courierCharge != null ? courierCharge : status == ShipmentStatus.DELIVERED ? courierFee : null;
    }

    /** Return fee, with documents from before the COD module read from {@code courierFee}. */
    public Long effectiveReturnFee() {
        return returnFee != null ? returnFee : status == ShipmentStatus.RETURNED ? courierFee : null;
    }
}
