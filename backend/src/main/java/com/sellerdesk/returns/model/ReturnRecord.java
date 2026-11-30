package com.sellerdesk.returns.model;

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
 * One return of (some of) an order's items (docs/modules/RETURNS.md §2). Named {@code ReturnRecord}
 * because "Return" alone reads like the Java keyword; the collection is {@code returns}.
 *
 * <p><b>Saved as a whole only once</b> ({@code insert}). Every later change is a targeted update
 * with a condition on the status (and for edits the version), like orders.
 *
 * <p>All indexes start with {@code shopId} (docs/SCHEMA.md §10). Two are unique and partial:
 * {@code shipmentId} (one return per returned shipment, so a repeated courier event or the sweep can
 * never create a second one) and {@code requestId} (a repeated manual create returns the first).
 */
@Getter
@Setter
@NoArgsConstructor
@ToString
@Document("returns")
@CompoundIndexes({
        @CompoundIndex(name = "shopId_status_createdAt_id", def = "{'shopId': 1, 'status': 1, 'createdAt': -1, '_id': -1}"),
        @CompoundIndex(name = "shopId_createdAt_id", def = "{'shopId': 1, 'createdAt': -1, '_id': -1}"),
        @CompoundIndex(name = "shopId_orderId_createdAt", def = "{'shopId': 1, 'orderId': 1, 'createdAt': -1}"),
        @CompoundIndex(name = "shopId_shipmentId", def = "{'shopId': 1, 'shipmentId': 1}", unique = true,
                partialFilter = "{'shipmentId': {'$exists': true}}"),
        @CompoundIndex(name = "shopId_requestId", def = "{'shopId': 1, 'requestId': 1}", unique = true,
                partialFilter = "{'requestId': {'$exists': true}}"),
        @CompoundIndex(name = "shopId_reason_createdAt_id", def = "{'shopId': 1, 'reason': 1, 'createdAt': -1, '_id': -1}"),
        @CompoundIndex(name = "shopId_customerId_createdAt", def = "{'shopId': 1, 'customerId': 1, 'createdAt': -1}"),
        // Profit: return losses by loss date (docs/modules/PROFIT.md §5.2).
        @CompoundIndex(name = "shopId_receivedAt", def = "{'shopId': 1, 'receivedAt': 1}",
                partialFilter = "{'receivedAt': {'$exists': true}}"),
        @CompoundIndex(name = "shopId_closedAt", def = "{'shopId': 1, 'closedAt': 1}",
                partialFilter = "{'closedAt': {'$exists': true}}")
})
public class ReturnRecord extends AuditableDocument {

    @Id
    private String id;

    @Field(targetType = FieldType.OBJECT_ID)
    private String shopId;

    @Field(targetType = FieldType.OBJECT_ID)
    private String orderId;

    /** Display snapshot, {@code SD-1042}. */
    private String orderNumber;

    /** The number alone ({@code 1042}), for search. */
    private long orderNumberValue;

    @Field(targetType = FieldType.OBJECT_ID)
    private String customerId;

    private String customerName;

    /** Normalized {@code 01XXXXXXXXX}, snapshot. */
    private String customerPhone;

    /** The returned courier shipment (RTO); {@code null} (not stored) for manual returns without one. */
    @Field(targetType = FieldType.OBJECT_ID)
    private String shipmentId;

    private ReturnKind kind;

    private ReturnSource source;

    private ReturnStatus status;

    private ReturnReason reason;

    private List<ReturnItem> items = new ArrayList<>();

    /** Poisha, {@code 0–500000}; {@code null} = not entered yet. Required before {@code CLOSED}. */
    private Long returnShippingLoss;

    private String notes;

    /** Client UUID of a manual create (lowercase). */
    private String requestId;

    @Field(targetType = FieldType.OBJECT_ID)
    private String createdBy;

    private String createdByName;

    @Field(targetType = FieldType.OBJECT_ID)
    private String receivedBy;

    private String receivedByName;

    private Instant receivedAt;

    @Field(targetType = FieldType.OBJECT_ID)
    private String closedBy;

    private String closedByName;

    private Instant closedAt;

    @Version
    private Long version;
}
