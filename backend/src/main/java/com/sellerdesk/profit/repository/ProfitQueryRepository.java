package com.sellerdesk.profit.repository;

import com.mongodb.MongoExecutionTimeoutException;
import com.sellerdesk.analytics.service.AnalyticsRange;
import com.sellerdesk.common.error.BusinessRuleException;
import com.sellerdesk.profit.dto.ProfitResponses;
import com.sellerdesk.profit.service.ProfitCalculator;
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
 * The profit pipelines (docs/modules/PROFIT.md §5). Read-only.
 *
 * <p><b>Every pipeline's first stage is {@code $match} on {@code shopId}</b> plus the date range, on
 * an index that starts with {@code shopId}, and the {@code $lookup} into shipments matches
 * {@code shopId} too ({@code ProfitQueryRepositoryTest} checks every builder). Plain BSON, so the
 * pipelines read exactly as MongoDB runs them.
 *
 * <p>Like Analytics, this class reads {@code orders}, {@code shipments}, {@code returns} and
 * {@code expenses} directly: a documented, read-only exception to "only the owner touches its
 * collection" (docs/ARCHITECTURE.md §1). Nothing here writes.
 *
 * <p>Each run has {@code maxTimeMS} 5 s and no disk use; a timeout is {@code 503 PROFIT_TIMEOUT}.
 */
@Repository
@RequiredArgsConstructor
public class ProfitQueryRepository {

    public static final long MAX_TIME_MS = 5_000;

    private final MongoTemplate mongoTemplate;

    public List<Document> run(String collection, List<Document> pipeline) {
        try {
            return mongoTemplate.getCollection(collection).aggregate(pipeline)
                    .maxTime(MAX_TIME_MS, TimeUnit.MILLISECONDS)
                    .allowDiskUse(false)
                    .into(new ArrayList<>());
        } catch (MongoExecutionTimeoutException e) {
            throw new BusinessRuleException(HttpStatus.SERVICE_UNAVAILABLE, "PROFIT_TIMEOUT",
                    "This took too long. Try a shorter date range");
        }
    }

    // ==== Summary =========================================================================

    /** Delivered orders of the range, in at most four groups (cost known? fees known?). */
    public List<ProfitCalculator.OrderGroup> deliveredGroups(String shopId, AnalyticsRange range) {
        List<ProfitCalculator.OrderGroup> groups = new ArrayList<>();
        for (Document d : run("orders", deliveredGroupsPipeline(shopId, range))) {
            Document id = d.get("_id", Document.class);
            groups.add(new ProfitCalculator.OrderGroup(Boolean.TRUE.equals(id.getBoolean("costed")),
                    Boolean.TRUE.equals(id.getBoolean("feesKnown")), num(d, "orders"), num(d, "revenue"), num(d, "cogs"),
                    num(d, "courierCharges"), num(d, "codFees")));
        }
        return groups;
    }

    /** {@code RECEIVED} / {@code CLOSED} returns whose loss date is in the range (few: a few % of orders). */
    public List<ProfitCalculator.ReturnFact> returnFacts(String shopId, AnalyticsRange range) {
        List<ProfitCalculator.ReturnFact> facts = new ArrayList<>();
        for (Document d : run("returns", returnsPipeline(shopId, range))) {
            List<ProfitCalculator.ReturnItemFact> items = new ArrayList<>();
            for (Document i : d.getList("items", Document.class, List.of())) {
                items.add(new ProfitCalculator.ReturnItemFact(longOrNull(i, "unitCost"), intOr(i, "expectedQuantity", 0),
                        intOrNull(i, "damagedQuantity"), intOrNull(i, "missingQuantity")));
            }
            facts.add(new ProfitCalculator.ReturnFact("RTO".equals(d.getString("kind")),
                    longOrNull(d, "returnShippingLoss"), items));
        }
        return facts;
    }

    /** Returns still {@code EXPECTED} (not range-based: they have no loss yet). */
    public long pendingReturns(String shopId) {
        List<Document> result = run("returns", pendingReturnsPipeline(shopId));
        return result.isEmpty() ? 0 : num(result.get(0), "n");
    }

    /** Not archived expenses of the range per category: {@code {_id: category, total, count}}. */
    public List<Document> expensesByCategory(String shopId, AnalyticsRange range) {
        return run("expenses", expensesPipeline(shopId, range));
    }

    // ==== Per product =====================================================================

    /**
     * @param costed true: costed orders (margin rows); false: orders with an unknown cost (excluded units)
     * @param level  {@code product} or {@code variant}
     */
    public List<Document> productRows(String shopId, AnalyticsRange range, String level, boolean costed) {
        return run("orders", productsPipeline(shopId, range, level, costed));
    }

    // ==== Excluded orders =================================================================

    public record ExcludedPage(List<ProfitResponses.ExcludedOrderRow> rows, long total) {
    }

    /** @param reason {@code null} = both reasons */
    public ExcludedPage excludedOrders(String shopId, AnalyticsRange range, ProfitResponses.Reason reason, int page, int size) {
        List<Document> result = run("orders", excludedOrdersPipeline(shopId, range, reason, page, size));
        Document facet = result.isEmpty() ? new Document() : result.get(0);
        List<ProfitResponses.ExcludedOrderRow> rows = new ArrayList<>();
        for (Document d : facet.getList("rows", Document.class, List.of())) {
            List<ProfitResponses.Reason> reasons = new ArrayList<>();
            if (!Boolean.TRUE.equals(d.getBoolean("costed"))) {
                reasons.add(ProfitResponses.Reason.COST_UNKNOWN);
            }
            if (!Boolean.TRUE.equals(d.getBoolean("feesKnown"))) {
                reasons.add(ProfitResponses.Reason.FEES_UNKNOWN);
            }
            rows.add(new ProfitResponses.ExcludedOrderRow(d.getObjectId("_id").toHexString(),
                    d.getString("orderNumberPrefix") + "-" + num(d, "orderNumber"),
                    d.getDate("deliveredAt").toInstant(), num(d, "total"), reasons));
        }
        List<Document> total = facet.getList("total", Document.class, List.of());
        return new ExcludedPage(rows, total.isEmpty() ? 0 : num(total.get(0), "n"));
    }

    // ==== Pipeline builders (package-visible for the shopId-first test) ====================

    /** {@code $match {shopId, <dateField> in [start, end)}}: always the first stage. */
    static Document matchShopAndRange(String shopId, String dateField, AnalyticsRange r, Document more) {
        Document match = new Document("shopId", new ObjectId(shopId))
                .append(dateField, range(r));
        if (more != null) {
            match.putAll(more);
        }
        return new Document("$match", match);
    }

    private static Document range(AnalyticsRange r) {
        return new Document("$gte", Date.from(r.start())).append("$lt", Date.from(r.end()));
    }

    /**
     * Delivered orders with three computed facts: {@code costed} (every item has a {@code unitCost}),
     * {@code cogs} (Σ unitCost × quantity, unknown = 0, only used when costed) and {@code feesKnown}
     * (a DELIVERED shipment of the same shop with both fees), plus the shipment's fees.
     */
    static List<Document> deliveredWithFacts(String shopId, AnalyticsRange r) {
        Document costed = new Document("$allElementsTrue", List.of(new Document("$map", new Document("input", "$items")
                .append("in", new Document("$ne", java.util.Arrays.asList(
                        new Document("$ifNull", java.util.Arrays.asList("$$this.unitCost", null)), null))))));
        Document cogs = new Document("$sum", new Document("$map", new Document("input", "$items")
                .append("in", new Document("$multiply", List.of(
                        new Document("$ifNull", List.of("$$this.unitCost", 0)), "$$this.quantity")))));
        Document lookup = new Document("from", "shipments").append("let", new Document("o", "$_id"))
                .append("as", "ship")
                .append("pipeline", List.of(
                        new Document("$match", new Document("shopId", new ObjectId(shopId)).append("status", "DELIVERED")
                                .append("$expr", new Document("$eq", List.of("$orderId", "$$o")))),
                        new Document("$project", new Document("courierCharge", 1).append("codFee", 1)),
                        new Document("$limit", 1)));
        Document feesKnown = new Document("$and", List.of(
                new Document("$ne", java.util.Arrays.asList(new Document("$ifNull", java.util.Arrays.asList("$ship.courierCharge", null)), null)),
                new Document("$ne", java.util.Arrays.asList(new Document("$ifNull", java.util.Arrays.asList("$ship.codFee", null)), null))));
        return new ArrayList<>(List.of(
                matchShopAndRange(shopId, "deliveredAt", r, new Document("status", "DELIVERED")),
                new Document("$project", new Document("orderNumber", 1).append("orderNumberPrefix", 1)
                        .append("deliveredAt", 1).append("total", 1).append("costed", costed).append("cogs", cogs)),
                new Document("$lookup", lookup),
                new Document("$set", new Document("ship", new Document("$arrayElemAt", List.of("$ship", 0)))),
                new Document("$set", new Document("feesKnown", feesKnown))));
    }

    static List<Document> deliveredGroupsPipeline(String shopId, AnalyticsRange r) {
        List<Document> pipeline = deliveredWithFacts(shopId, r);
        pipeline.add(new Document("$group", new Document("_id", new Document("costed", "$costed").append("feesKnown", "$feesKnown"))
                .append("orders", new Document("$sum", 1))
                .append("revenue", new Document("$sum", "$total"))
                .append("cogs", new Document("$sum", "$cogs"))
                .append("courierCharges", new Document("$sum", new Document("$ifNull", List.of("$ship.courierCharge", 0))))
                .append("codFees", new Document("$sum", new Document("$ifNull", List.of("$ship.codFee", 0))))));
        return pipeline;
    }

    static List<Document> excludedOrdersPipeline(String shopId, AnalyticsRange r, ProfitResponses.Reason reason,
                                                 int page, int size) {
        List<Document> pipeline = deliveredWithFacts(shopId, r);
        Document filter = reason == ProfitResponses.Reason.COST_UNKNOWN ? new Document("costed", false)
                : reason == ProfitResponses.Reason.FEES_UNKNOWN ? new Document("feesKnown", false)
                : new Document("$or", List.of(new Document("costed", false), new Document("feesKnown", false)));
        pipeline.add(new Document("$match", filter));
        pipeline.add(new Document("$sort", new Document("deliveredAt", -1).append("_id", -1)));
        pipeline.add(new Document("$facet", new Document("rows", List.of(
                new Document("$skip", (long) page * size), new Document("$limit", size)))
                .append("total", List.of(new Document("$count", "n")))));
        return pipeline;
    }

    /** Loss date: {@code receivedAt}, or {@code closedAt} for a return closed without being received. */
    static List<Document> returnsPipeline(String shopId, AnalyticsRange r) {
        Document match = new Document("shopId", new ObjectId(shopId))
                .append("status", new Document("$in", List.of("RECEIVED", "CLOSED")))
                .append("$or", List.of(
                        new Document("receivedAt", range(r)),
                        new Document("receivedAt", new Document("$exists", false)).append("closedAt", range(r))));
        return List.of(new Document("$match", match),
                new Document("$project", new Document("kind", 1).append("returnShippingLoss", 1)
                        .append("items.unitCost", 1).append("items.expectedQuantity", 1)
                        .append("items.damagedQuantity", 1).append("items.missingQuantity", 1)));
    }

    static List<Document> pendingReturnsPipeline(String shopId) {
        return List.of(new Document("$match", new Document("shopId", new ObjectId(shopId)).append("status", "EXPECTED")),
                new Document("$count", "n"));
    }

    static List<Document> expensesPipeline(String shopId, AnalyticsRange r) {
        return List.of(matchShopAndRange(shopId, "expenseDate", r, new Document("archived", false)),
                new Document("$group", new Document("_id", "$category")
                        .append("total", new Document("$sum", "$amount"))
                        .append("count", new Document("$sum", 1))));
    }

    /**
     * Costed: no item without {@code unitCost} ({@code {"items.unitCost": {$ne: null}}} matches only
     * when no element is null or missing). Uncosted: at least one such item.
     */
    static List<Document> productsPipeline(String shopId, AnalyticsRange r, String level, boolean costed) {
        String key = "variant".equals(level) ? "$items.variantId" : "$items.productId";
        Document group = new Document("_id", key)
                .append("name", new Document("$first", "$items.productName"))
                .append("variantName", new Document("$first", "$items.variantName"))
                .append("sku", new Document("$first", "$items.sku"))
                .append("productId", new Document("$first", "$items.productId"))
                .append("quantity", new Document("$sum", "$items.quantity"))
                .append("revenue", new Document("$sum", "$items.lineTotal"));
        if (costed) {
            group.append("cost", new Document("$sum", new Document("$multiply", List.of("$items.unitCost", "$items.quantity"))));
        }
        return List.of(
                matchShopAndRange(shopId, "deliveredAt", r, new Document("status", "DELIVERED")),
                new Document("$match", new Document("items.unitCost", costed ? new Document("$ne", null) : null)),
                new Document("$project", new Document("items", 1)),
                new Document("$unwind", "$items"),
                new Document("$group", group));
    }

    // ==== Reading numbers =================================================================

    static long num(Document d, String field) {
        Object v = d.get(field);
        return v instanceof Number n ? n.longValue() : 0;
    }

    private static Long longOrNull(Document d, String field) {
        Object v = d.get(field);
        return v instanceof Number n ? n.longValue() : null;
    }

    private static Integer intOrNull(Document d, String field) {
        Object v = d.get(field);
        return v instanceof Number n ? n.intValue() : null;
    }

    private static int intOr(Document d, String field, int fallback) {
        Object v = d.get(field);
        return v instanceof Number n ? n.intValue() : fallback;
    }
}
