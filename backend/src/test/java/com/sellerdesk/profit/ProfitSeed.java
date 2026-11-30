package com.sellerdesk.profit;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;

/**
 * The worked example of docs/modules/PROFIT.md §9.1, written straight to MongoDB with fixed Dhaka
 * times so every expected number is known. {@code factor} multiplies every amount (shop B uses 10 to
 * prove its numbers never leak into shop A's).
 *
 * <pre>
 * #  items              total   what happens (Dhaka)                     shipment fees
 * O1 TEE ×4, disc 5000  201000  delivered 2026-11-04 10:00                6000 + 2010
 * O2 CAP ×1, TEE ×1      96000  delivered 2026-11-10 15:00                6000 + 960
 * O3 MUG ×1 (no cost)    36000  delivered 2026-11-12 12:00                6000 + 360
 * O4 TEE ×1              56000  delivered 2026-11-15 12:00, by hand       none
 * O5 TEE ×3             156000  RETURNED (RTO) 2026-11-18 12:00           return fee 6000
 * O6 CAP ×2              86000  CANCELLED 2026-11-05                      none
 * O7 TEE ×1              56000  delivered 2026-10-31 23:30                6000 + 560
 * O8 CAP ×1              46000  delivered 2026-11-30 23:59                6000 + 460
 *
 * R1 O5 RTO            RECEIVED 2026-11-20: TEE 3 → restockable 2, damaged 1; loss 6000
 * R2 O1 AFTER_DELIVERY RECEIVED 2026-11-08: TEE 1 → damaged 1; loss 6000
 * R3 O2 AFTER_DELIVERY EXPECTED: CAP 1
 *
 * E1 ADS 2026-11-01 30000 · E2 PACKAGING 2026-11-15 5000 · E3 RENT 2026-11-30 20000
 * E4 SALARY 2026-11-20 50000 (archived) · E5 UTILITIES 2026-10-31 30000
 * </pre>
 * TEE: price 50000, cost 30000. CAP: price 40000, cost 25000. MUG: price 30000, no cost (the
 * {@code unitCost} field is missing, as on an order from before the field existed). Order numbers start
 * at 9001 (O1 = SD-9001), so orders created through the API in the same test never collide.
 */
public final class ProfitSeed {

    private static final ZoneId DHAKA = ZoneId.of("Asia/Dhaka");

    public final ObjectId tee = new ObjectId();
    public final ObjectId cap = new ObjectId();
    public final ObjectId mug = new ObjectId();
    public final ObjectId teeVariant = new ObjectId();
    public final ObjectId capVariant = new ObjectId();
    public final ObjectId mugVariant = new ObjectId();
    public final List<ObjectId> orders = new ArrayList<>();
    public final List<ObjectId> expenses = new ArrayList<>();

    private final MongoTemplate mongo;
    private final ObjectId shop;
    private final long factor;

    public ProfitSeed(MongoTemplate mongo, String shopId, long factor) {
        this.mongo = mongo;
        this.shop = new ObjectId(shopId);
        this.factor = factor;
    }

    public static Instant dhaka(String localDateTime) {
        return LocalDateTime.parse(localDateTime).atZone(DHAKA).toInstant();
    }

    public ProfitSeed seed() {
        ObjectId o1 = order("DELIVERED", "2026-11-04T10:00", 5_000, tee(4));
        ObjectId o2 = order("DELIVERED", "2026-11-10T15:00", 0, cap(1), tee(1));
        ObjectId o3 = order("DELIVERED", "2026-11-12T12:00", 0, mug(1));
        order("DELIVERED", "2026-11-15T12:00", 0, tee(1));
        ObjectId o5 = order("RETURNED", "2026-11-18T12:00", 0, tee(3));
        order("CANCELLED", "2026-11-05T12:00", 0, cap(2));
        ObjectId o7 = order("DELIVERED", "2026-10-31T23:30", 0, tee(1));
        ObjectId o8 = order("DELIVERED", "2026-11-30T23:59", 0, cap(1));

        delivered(o1, 2_010);
        delivered(o2, 960);
        delivered(o3, 360);
        delivered(o7, 560);
        delivered(o8, 460);
        mongo.insert(new Document("shopId", shop).append("orderId", o5).append("provider", "MOCK").append("status", "RETURNED")
                .append("returnFee", 6_000 * factor).append("createdAt", Date.from(dhaka("2026-11-16T12:00"))), "shipments");

        returnOf(o5, "RTO", "RECEIVED", "2026-11-20T12:00", 6_000L,
                returnItem(teeVariant, 30_000L, 3, 2, 1, 0));
        returnOf(o1, "AFTER_DELIVERY", "RECEIVED", "2026-11-08T12:00", 6_000L,
                returnItem(teeVariant, 30_000L, 1, 0, 1, 0));
        returnOf(o2, "AFTER_DELIVERY", "EXPECTED", null, null,
                returnItem(capVariant, 25_000L, 1, null, null, null));

        expense("ADS", "2026-11-01", 30_000, false);
        expense("PACKAGING", "2026-11-15", 5_000, false);
        expense("RENT", "2026-11-30", 20_000, false);
        expense("SALARY", "2026-11-20", 50_000, true);
        expense("UTILITIES", "2026-10-31", 30_000, false);
        return this;
    }

    // ---- items ----------------------------------------------------------------------------

    private Document tee(int qty) {
        return item(tee, teeVariant, "Tee", "M", "TEE", 50_000, 30_000L, qty);
    }

    private Document cap(int qty) {
        return item(cap, capVariant, "Cap", "One size", "CAP", 40_000, 25_000L, qty);
    }

    private Document mug(int qty) {
        return item(mug, mugVariant, "Mug", "White", "MUG", 30_000, null, qty);
    }

    private Document item(ObjectId product, ObjectId variant, String name, String variantName, String sku,
                          long price, Long cost, int qty) {
        Document d = new Document("productId", product).append("variantId", variant).append("sku", sku)
                .append("productName", name).append("variantName", variantName)
                .append("unitPrice", price * factor).append("quantity", qty).append("lineTotal", price * factor * qty);
        if (cost != null) {
            d.append("unitCost", cost * factor);
        }
        return d;
    }

    // ---- documents ------------------------------------------------------------------------

    private ObjectId order(String status, String at, long discount, Document... items) {
        long subtotal = Arrays.stream(items).mapToLong(i -> i.getLong("lineTotal")).sum();
        long total = subtotal - discount * factor + 6_000 * factor;
        Instant when = dhaka(at);
        ObjectId id = new ObjectId();
        Document order = new Document("_id", id).append("shopId", shop)
                .append("orderNumber", 9_001L + orders.size()).append("orderNumberPrefix", "SD")
                .append("customerId", new ObjectId())
                .append("customer", new Document("name", "Rahim").append("phone", "01712345678"))
                .append("items", List.of(items)).append("subtotal", subtotal).append("discount", discount * factor)
                .append("deliveryCharge", 6_000 * factor).append("total", total).append("advancePaid", 0L)
                .append("codAmount", total).append("status", status).append("source", "FACEBOOK")
                .append("statusHistory", List.of()).append("createdAt", Date.from(when.minusSeconds(3 * 86_400)));
        switch (status) {
            case "DELIVERED" -> order.append("deliveredAt", Date.from(when));
            case "RETURNED" -> order.append("returnedAt", Date.from(when));
            case "CANCELLED" -> order.append("cancelledAt", Date.from(when));
            default -> { }
        }
        mongo.insert(order, "orders");
        orders.add(id);
        return id;
    }

    private void delivered(ObjectId orderId, long codFee) {
        Document order = mongo.findById(orderId, Document.class, "orders");
        long total = order.getLong("total");
        mongo.insert(new Document("shopId", shop).append("orderId", orderId).append("provider", "MOCK")
                .append("status", "DELIVERED").append("codAmount", total).append("collectedAmount", total)
                .append("courierCharge", 6_000 * factor).append("codFee", codFee * factor)
                .append("finishedAt", order.getDate("deliveredAt")).append("createdAt", order.getDate("createdAt")), "shipments");
    }

    private static Document returnItem(ObjectId variant, Long cost, int expected, Integer restockable, Integer damaged,
                                       Integer missing) {
        Document d = new Document("variantId", variant).append("unitCost", cost).append("expectedQuantity", expected);
        if (restockable != null) {
            d.append("restockableQuantity", restockable).append("damagedQuantity", damaged).append("missingQuantity", missing);
        }
        return d;
    }

    private void returnOf(ObjectId orderId, String kind, String status, String receivedAt, Long loss, Document item) {
        if (item.get("unitCost") != null) {
            item.put("unitCost", item.getLong("unitCost") * factor);
        }
        Document r = new Document("shopId", shop).append("orderId", orderId).append("kind", kind).append("status", status)
                .append("reason", "WRONG_ITEM").append("items", List.of(item)).append("createdAt", Date.from(dhaka("2026-11-16T12:00")));
        if (loss != null) {
            r.append("returnShippingLoss", loss * factor);
        }
        if (receivedAt != null) {
            r.append("receivedAt", Date.from(dhaka(receivedAt)));
        }
        mongo.insert(r, "returns");
    }

    private void expense(String category, String day, long amount, boolean archived) {
        ObjectId id = new ObjectId();
        mongo.insert(new Document("_id", id).append("shopId", shop).append("category", category)
                .append("amount", amount * factor)
                .append("expenseDate", Date.from(LocalDate.parse(day).atStartOfDay(DHAKA).toInstant()))
                .append("archived", archived).append("version", 0L).append("createdByName", "Seed")
                .append("createdAt", Date.from(Instant.parse("2026-11-01T00:00:00Z"))), "expenses");
        expenses.add(id);
    }
}
