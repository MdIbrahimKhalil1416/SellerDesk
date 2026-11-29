package com.sellerdesk.analytics.repository;

import com.mongodb.MongoExecutionTimeoutException;
import com.sellerdesk.analytics.service.AnalyticsRange;
import com.sellerdesk.common.error.BusinessRuleException;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Repository;

/**
 * The analytics aggregation pipelines (docs/modules/ANALYTICS.md §2). Read-only.
 *
 * <p><b>Every pipeline's first stage is {@code $match} on {@code shopId}</b> plus the date range,
 * on an index that starts with {@code shopId}; {@code AnalyticsQueryRepositoryTest} checks every
 * builder. The pipelines are plain BSON so they can be read exactly as MongoDB runs them.
 *
 * <p>This class reads {@code orders}, {@code returns} and {@code shipments} directly: an aggregation
 * cannot be built from the owner modules' single-record methods. It is a documented, read-only
 * exception to "only the owner touches its collection" (docs/ARCHITECTURE.md §1); nothing here
 * writes.
 *
 * <p>Each run has {@code maxTimeMS} 5 s and no disk use; a timeout is {@code 503 ANALYTICS_TIMEOUT}.
 */
@Repository
@RequiredArgsConstructor
public class AnalyticsQueryRepository {

    public static final long MAX_TIME_MS = 5_000;
    public static final String TZ = "Asia/Dhaka";

    private final MongoTemplate mongoTemplate;

    /** Runs a pipeline built by one of the methods below. */
    public List<Document> run(String collection, List<Document> pipeline) {
        try {
            return mongoTemplate.getCollection(collection).aggregate(pipeline)
                    .maxTime(MAX_TIME_MS, TimeUnit.MILLISECONDS)
                    .allowDiskUse(false)
                    .into(new ArrayList<>());
        } catch (MongoExecutionTimeoutException e) {
            throw new BusinessRuleException(HttpStatus.SERVICE_UNAVAILABLE, "ANALYTICS_TIMEOUT",
                    "This took too long. Try a shorter date range");
        }
    }

    // ==== Building blocks =================================================================

    /** {@code $match {shopId, <dateField> in [start, end)}}: always the first stage. */
    static Document matchShopAndRange(String shopId, String dateField, AnalyticsRange r, Document more) {
        Document match = new Document("shopId", new ObjectId(shopId))
                .append(dateField, new Document("$gte", Date.from(r.start())).append("$lt", Date.from(r.end())));
        if (more != null) {
            match.putAll(more);
        }
        return new Document("$match", match);
    }

    /** {@code $dateTrunc} in Dhaka; weeks start on Saturday. */
    static Document truncate(String field, AnalyticsRange.Granularity granularity) {
        Document args = new Document("date", "$" + field).append("unit", granularity.mongoUnit()).append("timezone", TZ);
        if (granularity == AnalyticsRange.Granularity.WEEK) {
            args.append("startOfWeek", "saturday");
        }
        return new Document("$dateTrunc", args);
    }

    static Document ifStatus(String status, Object then) {
        return new Document("$cond", List.of(new Document("$eq", List.of("$status", status)), then, 0));
    }

    static Document unlessCancelled(Object then) {
        return new Document("$cond", List.of(new Document("$ne", List.of("$status", "CANCELLED")), then, 0));
    }

    static Document sum(Object value) {
        return new Document("$sum", value);
    }

    // ==== 2.1 Sales ======================================================================

    /** Orders created in the range, per bucket: count, cancelled, sales (not cancelled). */
    public List<Document> salesCreated(String shopId, AnalyticsRange r, AnalyticsRange.Granularity g) {
        return List.of(
                matchShopAndRange(shopId, "createdAt", r, null),
                new Document("$group", new Document("_id", truncate("createdAt", g))
                        .append("orders", sum(1))
                        .append("cancelled", sum(ifStatus("CANCELLED", 1)))
                        .append("sales", sum(unlessCancelled("$total")))));
    }

    /** Orders delivered in the range, per bucket of the delivery date. */
    public List<Document> salesDelivered(String shopId, AnalyticsRange r, AnalyticsRange.Granularity g) {
        return List.of(
                matchShopAndRange(shopId, "deliveredAt", r, null),
                new Document("$group", new Document("_id", truncate("deliveredAt", g))
                        .append("deliveredOrders", sum(1))
                        .append("deliveredRevenue", sum("$total"))));
    }

    /** How many orders reached {@code dateField} (deliveredAt / returnedAt) in the range. */
    public List<Document> countFinished(String shopId, String dateField, AnalyticsRange r) {
        return List.of(matchShopAndRange(shopId, dateField, r, null), new Document("$count", "n"));
    }

    /** Σ collected COD of shipments delivered in the range (missing collectedAmount = codAmount). */
    public List<Document> codCollected(String shopId, AnalyticsRange r) {
        return List.of(
                matchShopAndRange(shopId, "finishedAt", r, new Document("status", "DELIVERED")),
                new Document("$group", new Document("_id", null)
                        .append("collected", sum(new Document("$ifNull", List.of("$collectedAmount", "$codAmount"))))));
    }

    // ==== 2.3 Top products ===============================================================

    /** @param byVariant group by variant (else by product); @param byQuantity sort by units (else revenue) */
    public List<Document> topProducts(String shopId, AnalyticsRange r, boolean byVariant, boolean byQuantity, int limit) {
        Document group = new Document("_id", byVariant ? "$items.variantId" : "$items.productId")
                .append("productId", new Document("$first", "$items.productId"))
                .append("productName", new Document("$first", "$items.productName"))
                .append("quantity", sum("$items.quantity"))
                .append("revenue", sum("$items.lineTotal"))
                .append("orderIds", new Document("$addToSet", "$_id"));
        if (byVariant) {
            group.append("variantName", new Document("$first", "$items.variantName"))
                    .append("sku", new Document("$first", "$items.sku"));
        }
        Document sort = byQuantity ? new Document("quantity", -1).append("revenue", -1).append("_id", 1)
                : new Document("revenue", -1).append("quantity", -1).append("_id", 1);
        return List.of(
                matchShopAndRange(shopId, "createdAt", r, new Document("status", new Document("$ne", "CANCELLED"))),
                new Document("$unwind", "$items"),
                new Document("$group", group),
                new Document("$sort", sort),
                new Document("$limit", limit),
                new Document("$addFields", new Document("orders", new Document("$size", "$orderIds"))),
                new Document("$project", new Document("orderIds", 0)));
    }

    /** Current names of the top products (they may have been renamed since). */
    public List<Document> productNames(String shopId, List<ObjectId> productIds) {
        return List.of(
                new Document("$match", new Document("shopId", new ObjectId(shopId)).append("_id", new Document("$in", productIds))),
                new Document("$project", new Document("name", 1).append("variants.variantId", 1).append("variants.name", 1)));
    }

    // ==== 2.4 Funnel =====================================================================

    /** Orders created in the range and every status each one ever reached. */
    public List<Document> funnel(String shopId, AnalyticsRange r) {
        Document group = new Document("_id", null).append("created", sum(1));
        for (String status : List.of("CONFIRMED", "PACKED", "SHIPPED", "DELIVERED", "RETURNED", "CANCELLED")) {
            group.append(status.toLowerCase(java.util.Locale.ROOT),
                    sum(new Document("$cond", List.of(new Document("$in", List.of(status, "$reached")), 1, 0))));
        }
        group.append("stillOpen", sum(new Document("$cond", List.of(
                new Document("$in", List.of("$status", List.of("PENDING", "CONFIRMED", "PACKED", "SHIPPED"))), 1, 0))));
        return List.of(
                matchShopAndRange(shopId, "createdAt", r, null),
                new Document("$project", new Document("status", 1)
                        .append("reached", new Document("$ifNull", List.of("$statusHistory.to", List.of())))),
                new Document("$group", group));
    }

    // ==== 2.5 Sources ====================================================================

    public List<Document> sources(String shopId, AnalyticsRange r) {
        return List.of(
                matchShopAndRange(shopId, "createdAt", r, null),
                new Document("$group", new Document("_id", "$source")
                        .append("orders", sum(1))
                        .append("notCancelled", sum(unlessCancelled(1)))
                        .append("sales", sum(unlessCancelled("$total")))
                        .append("delivered", sum(ifStatus("DELIVERED", 1)))));
    }

    // ==== 2.6 Returns ====================================================================

    public List<Document> returnsByReason(String shopId, AnalyticsRange r) {
        return List.of(
                matchShopAndRange(shopId, "createdAt", r, null),
                new Document("$group", new Document("_id", new Document("kind", "$kind").append("reason", "$reason"))
                        .append("returns", sum(1))
                        .append("units", sum(sum("$items.expectedQuantity")))
                        .append("damaged", sum(sum("$items.damagedQuantity")))
                        .append("loss", sum(new Document("$ifNull", List.of("$returnShippingLoss", 0))))));
    }

    // ==== 2.7 Couriers ===================================================================

    public List<Document> couriers(String shopId, AnalyticsRange r) {
        Document delivered = new Document("$eq", List.of("$status", "DELIVERED"));
        return List.of(
                matchShopAndRange(shopId, "finishedAt", r,
                        new Document("status", new Document("$in", List.of("DELIVERED", "RETURNED")))),
                new Document("$group", new Document("_id", "$provider")
                        .append("delivered", sum(ifStatus("DELIVERED", 1)))
                        .append("returned", sum(ifStatus("RETURNED", 1)))
                        .append("codMismatches", sum(new Document("$cond", List.of(
                                new Document("$eq", List.of("$codMismatch", true)), 1, 0))))
                        .append("collected", sum(new Document("$cond", List.of(delivered,
                                new Document("$ifNull", List.of("$collectedAmount", "$codAmount")), 0))))
                        // Booking → delivered; null for returned ones, which $avg skips.
                        .append("avgDeliveryMillis", new Document("$avg", new Document("$cond", java.util.Arrays.asList(delivered,
                                new Document("$subtract", List.of("$finishedAt", "$createdAt")), null))))));
    }
}
