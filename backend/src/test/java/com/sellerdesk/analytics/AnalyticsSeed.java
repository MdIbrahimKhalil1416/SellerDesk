package com.sellerdesk.analytics;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;

/**
 * Fixed analytics data written straight to MongoDB (docs/modules/ANALYTICS.md §8), so every
 * expected number is known. All times are Dhaka times. {@code factor} multiplies every amount
 * (shop B uses 10 to prove its numbers never leak into shop A's).
 *
 * <pre>
 * # created (Dhaka)   source     path                         total    items
 * 1 2026-10-02 10:00  FACEBOOK   → DELIVERED 10-04 15:00      100000   TEE-M ×2 @ 45000
 * 2 2026-10-02 23:30  MESSENGER  → DELIVERED 10-05 15:00       60000   CAP-1 ×1 @ 50000
 * 3 2026-10-03 00:30  FACEBOOK   → RETURNED  10-06 12:00      150000   TEE-M ×3 @ 45000
 * 4 2026-10-03 12:00  WHATSAPP   → CANCELLED 10-03 13:00       80000   TEE-L ×1 @ 70000
 * 5 2026-10-09 09:00  FACEBOOK   PENDING                       50000   CAP-1 ×1 @ 40000
 * 6 2026-10-31 23:59  PHONE      → DELIVERED 11-01 12:00      200000   TEE-L ×2 @ 90000
 * 7 2026-11-01 00:30  OTHER      PENDING                       30000   CAP-1 ×1 @ 30000
 * </pre>
 * Shipments (MOCK) for 1, 2, 3, 6, each booked 48 h before it finished; shipment 2 collected 55000
 * (a COD mismatch). Returns: AFTER_DELIVERY on order 1 (10-08, WRONG_ITEM, loss 6000, 1 unit) and RTO
 * on order 3 (10-06, CUSTOMER_REFUSED, loss 6000, 3 units).
 */
public final class AnalyticsSeed {

    private static final ZoneId DHAKA = ZoneId.of("Asia/Dhaka");

    public final ObjectId tee = new ObjectId();
    public final ObjectId cap = new ObjectId();
    public final ObjectId teeM = new ObjectId();
    public final ObjectId teeL = new ObjectId();
    public final ObjectId cap1 = new ObjectId();

    private final MongoTemplate mongo;
    private final ObjectId shop;
    private final long factor;
    private final List<ObjectId> orderIds = new ArrayList<>();

    public AnalyticsSeed(MongoTemplate mongo, String shopId, long factor) {
        this.mongo = mongo;
        this.shop = new ObjectId(shopId);
        this.factor = factor;
    }

    public static Instant dhaka(String localDateTime) {
        return LocalDateTime.parse(localDateTime).atZone(DHAKA).toInstant();
    }

    public AnalyticsSeed seed() {
        order("2026-10-02T10:00", "FACEBOOK", "DELIVERED", "2026-10-04T15:00", 100_000, item(tee, teeM, "Tee", "M", "TEE-M", 45_000, 2));
        order("2026-10-02T23:30", "MESSENGER", "DELIVERED", "2026-10-05T15:00", 60_000, item(cap, cap1, "Cap", "One size", "CAP-1", 50_000, 1));
        order("2026-10-03T00:30", "FACEBOOK", "RETURNED", "2026-10-06T12:00", 150_000, item(tee, teeM, "Tee", "M", "TEE-M", 45_000, 3));
        order("2026-10-03T12:00", "WHATSAPP", "CANCELLED", "2026-10-03T13:00", 80_000, item(tee, teeL, "Tee", "L", "TEE-L", 70_000, 1));
        order("2026-10-09T09:00", "FACEBOOK", "PENDING", null, 50_000, item(cap, cap1, "Cap", "One size", "CAP-1", 40_000, 1));
        order("2026-10-31T23:59", "PHONE", "DELIVERED", "2026-11-01T12:00", 200_000, item(tee, teeL, "Tee", "L", "TEE-L", 90_000, 2));
        order("2026-11-01T00:30", "OTHER", "PENDING", null, 30_000, item(cap, cap1, "Cap", "One size", "CAP-1", 30_000, 1));

        shipment(orderIds.get(0), "DELIVERED", "2026-10-04T15:00", 100_000, 100_000L);
        shipment(orderIds.get(1), "DELIVERED", "2026-10-05T15:00", 60_000, 55_000L);
        shipment(orderIds.get(2), "RETURNED", "2026-10-06T12:00", 150_000, null);
        shipment(orderIds.get(5), "DELIVERED", "2026-11-01T12:00", 200_000, 200_000L);

        returnOf(orderIds.get(0), "AFTER_DELIVERY", "WRONG_ITEM", "2026-10-08T10:00", 1, 0);
        returnOf(orderIds.get(2), "RTO", "CUSTOMER_REFUSED", "2026-10-06T12:00", 3, 1);
        return this;
    }

    private Document item(ObjectId product, ObjectId variant, String name, String variantName, String sku, long price, int qty) {
        return new Document("productId", product).append("variantId", variant).append("sku", sku)
                .append("productName", name).append("variantName", variantName)
                .append("unitPrice", price * factor).append("quantity", qty).append("lineTotal", price * factor * qty);
    }

    private void order(String created, String source, String status, String finished, long total, Document item) {
        Instant createdAt = dhaka(created);
        List<Document> history = new ArrayList<>();
        history.add(change(null, "PENDING", createdAt));
        String previous = "PENDING";
        if (!status.equals("PENDING") && !status.equals("CANCELLED")) {
            for (String next : List.of("CONFIRMED", "PACKED", "SHIPPED")) {
                history.add(change(previous, next, createdAt.plus(Duration.ofHours(1))));
                previous = next;
            }
        }
        Document order = new Document("_id", new ObjectId()).append("shopId", shop)
                .append("orderNumber", (long) orderIds.size() + 1).append("orderNumberPrefix", "SD")
                .append("customerId", new ObjectId())
                .append("customer", new Document("name", "Rahim").append("phone", "01712345678"))
                .append("items", List.of(item)).append("total", total * factor).append("codAmount", total * factor)
                .append("status", status).append("source", source).append("createdAt", Date.from(createdAt));
        if (finished != null) {
            Instant at = dhaka(finished);
            history.add(change(previous, status, at));
            order.append(switch (status) {
                case "DELIVERED" -> "deliveredAt";
                case "RETURNED" -> "returnedAt";
                default -> "cancelledAt";
            }, Date.from(at));
        }
        order.append("statusHistory", history);
        mongo.insert(order, "orders");
        orderIds.add(order.getObjectId("_id"));
    }

    private static Document change(String from, String to, Instant at) {
        return new Document("from", from).append("to", to).append("at", Date.from(at));
    }

    private void shipment(ObjectId orderId, String status, String finished, long cod, Long collected) {
        Instant finishedAt = dhaka(finished);
        Document s = new Document("shopId", shop).append("orderId", orderId).append("provider", "MOCK")
                .append("status", status).append("codAmount", cod * factor)
                .append("createdAt", Date.from(finishedAt.minus(Duration.ofHours(48))))
                .append("finishedAt", Date.from(finishedAt));
        if (collected != null) {
            s.append("collectedAmount", collected * factor).append("codMismatch", collected.longValue() != cod);
        }
        mongo.insert(s, "shipments");
    }

    private void returnOf(ObjectId orderId, String kind, String reason, String created, int units, int damaged) {
        mongo.insert(new Document("shopId", shop).append("orderId", orderId).append("kind", kind).append("reason", reason)
                .append("status", "RECEIVED").append("returnShippingLoss", 6_000 * factor)
                .append("items", List.of(new Document("expectedQuantity", units).append("damagedQuantity", damaged)))
                .append("createdAt", Date.from(dhaka(created))), "returns");
    }
}
