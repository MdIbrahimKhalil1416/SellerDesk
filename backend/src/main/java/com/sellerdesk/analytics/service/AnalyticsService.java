package com.sellerdesk.analytics.service;

import com.sellerdesk.analytics.dto.AnalyticsResponses;
import com.sellerdesk.analytics.repository.AnalyticsQueryRepository;
import com.sellerdesk.analytics.service.AnalyticsRange.Granularity;
import com.sellerdesk.cod.dto.CodResponses;
import com.sellerdesk.cod.service.SettlementService;
import com.sellerdesk.common.config.CacheConfig;
import com.sellerdesk.common.error.FieldValidationException;
import com.sellerdesk.common.security.CurrentUser;
import com.sellerdesk.courier.model.CourierCode;
import com.sellerdesk.inventory.service.InventoryService;
import com.sellerdesk.order.model.OrderSource;
import com.sellerdesk.returns.model.ReturnKind;
import com.sellerdesk.returns.model.ReturnReason;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import lombok.RequiredArgsConstructor;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Service;

/**
 * Analytics (docs/modules/ANALYTICS.md). Read-only.
 *
 * <p>The shop is always {@link CurrentUser#shopId()} and is <b>part of every cache key</b>, so one
 * shop can never be served another shop's numbers. Range-based results are cached for 2 minutes
 * ({@link CacheConfig#ANALYTICS}); "now" numbers (stock, outstanding COD) are not cached.
 */
@Service
@RequiredArgsConstructor
public class AnalyticsService {

    public static final int MAX_TOP = 50;

    private final AnalyticsQueryRepository repository;
    private final SettlementService settlementService;
    private final InventoryService inventoryService;
    private final CurrentUser currentUser;
    private final CacheManager cacheManager;
    private final Clock clock;

    /** The cache key: shop + metric + range + options. */
    record Key(String shopId, String metric, LocalDate from, LocalDate to, String options) {
    }

    // ==== Endpoints ======================================================================

    public AnalyticsResponses.Sales sales(String from, String to, String granularity) {
        AnalyticsRange range = AnalyticsRange.parse(from, to, clock);
        Granularity g = parseEnum(Granularity.class, granularity, "granularity", Granularity.DAY);
        range.requireFits(g);
        String shopId = currentUser.shopId();
        return cached(new Key(shopId, "sales", range.from(), range.to(), g.name()), () -> computeSales(shopId, range, g));
    }

    public AnalyticsResponses.TopProducts topProducts(String from, String to, String level, String by, Integer limit) {
        AnalyticsRange range = AnalyticsRange.parse(from, to, clock);
        String lvl = option(level, "level", "product", "product", "variant");
        String sortBy = option(by, "by", "revenue", "revenue", "quantity");
        int n = limit == null ? 10 : limit;
        if (n < 1 || n > MAX_TOP) {
            throw new FieldValidationException("limit", "must be 1 to " + MAX_TOP);
        }
        String shopId = currentUser.shopId();
        return cached(new Key(shopId, "top", range.from(), range.to(), lvl + ":" + sortBy + ":" + n),
                () -> computeTop(shopId, range, lvl, sortBy, n));
    }

    public AnalyticsResponses.Funnel funnel(String from, String to) {
        AnalyticsRange range = AnalyticsRange.parse(from, to, clock);
        String shopId = currentUser.shopId();
        return cached(new Key(shopId, "funnel", range.from(), range.to(), ""), () -> computeFunnel(shopId, range));
    }

    public AnalyticsResponses.Sources sources(String from, String to) {
        AnalyticsRange range = AnalyticsRange.parse(from, to, clock);
        String shopId = currentUser.shopId();
        return cached(new Key(shopId, "sources", range.from(), range.to(), ""), () -> computeSources(shopId, range));
    }

    public AnalyticsResponses.Returns returns(String from, String to) {
        AnalyticsRange range = AnalyticsRange.parse(from, to, clock);
        String shopId = currentUser.shopId();
        return cached(new Key(shopId, "returns", range.from(), range.to(), ""), () -> computeReturns(shopId, range));
    }

    public AnalyticsResponses.Couriers couriers(String from, String to) {
        AnalyticsRange range = AnalyticsRange.parse(from, to, clock);
        String shopId = currentUser.shopId();
        return cached(new Key(shopId, "couriers", range.from(), range.to(), ""), () -> computeCouriers(shopId, range));
    }

    /** Not cached: it should be current, and it is cheap. */
    public AnalyticsResponses.Stock stock() {
        long low = inventoryService.list(null, "LOW", false, null, 0, 1).totalElements();
        long out = inventoryService.list(null, "OUT", false, null, 0, 1).totalElements();
        return new AnalyticsResponses.Stock(low, out, Instant.now(clock));
    }

    /** Not cached: it should be current. Same numbers as {@code GET /cod/summary}. */
    public AnalyticsResponses.CodOutstanding codOutstanding() {
        List<CodResponses.Outstanding> rows = settlementService.summary();
        long total = 0;
        for (CodResponses.Outstanding o : rows) {
            total = Math.addExact(total, o.outstanding());
        }
        return new AnalyticsResponses.CodOutstanding(rows, total, Instant.now(clock));
    }

    /** The headline numbers, each from its detail metric (so they share cache entries). */
    public AnalyticsResponses.Overview overview(String from, String to) {
        AnalyticsRange range = AnalyticsRange.parse(from, to, clock);
        String f = range.from().toString();
        String t = range.to().toString();
        // The overview needs totals only, so the coarsest granularity that fits is enough.
        AnalyticsResponses.SalesTotals totals = sales(f, t, range.days() > AnalyticsRange.MAX_DAILY_DAYS ? "MONTH" : "DAY").totals();
        AnalyticsResponses.Returns returns = returns(f, t);
        AnalyticsResponses.Couriers couriers = couriers(f, t);
        long delivered = 0;
        long finished = 0;
        for (AnalyticsResponses.CourierRow row : couriers.rows()) {
            delivered += row.delivered();
            finished += row.delivered() + row.returned();
        }
        AnalyticsResponses.Stock stock = stock();
        return new AnalyticsResponses.Overview(range.from(), range.to(), totals.orders(), totals.sales(),
                totals.deliveredRevenue(), totals.averageOrderValue(), totals.deliveryRate(), returns.rto().rate(),
                Rates.basisPoints(delivered, finished), codOutstanding().total(), stock.low(), stock.out(), Instant.now(clock));
    }

    // ==== Computation ====================================================================

    private AnalyticsResponses.Sales computeSales(String shopId, AnalyticsRange range, Granularity g) {
        Map<LocalDate, long[]> byBucket = new HashMap<>(); // orders, cancelled, sales, deliveredOrders, deliveredRevenue
        for (Document d : repository.run("orders", repository.salesCreated(shopId, range, g))) {
            long[] v = byBucket.computeIfAbsent(bucketOf(d), k -> new long[5]);
            v[0] = num(d, "orders");
            v[1] = num(d, "cancelled");
            v[2] = num(d, "sales");
        }
        for (Document d : repository.run("orders", repository.salesDelivered(shopId, range, g))) {
            long[] v = byBucket.computeIfAbsent(bucketOf(d), k -> new long[5]);
            v[3] = num(d, "deliveredOrders");
            v[4] = num(d, "deliveredRevenue");
        }
        LocalDate today = LocalDate.now(clock.withZone(AnalyticsRange.ZONE));
        List<AnalyticsResponses.SalesBucket> buckets = new ArrayList<>();
        long[] total = new long[5];
        for (LocalDate start : range.buckets(g)) {
            long[] v = byBucket.getOrDefault(start, new long[5]);
            for (int i = 0; i < 5; i++) {
                total[i] = Math.addExact(total[i], v[i]);
            }
            buckets.add(new AnalyticsResponses.SalesBucket(start, v[0], v[1], v[2], v[3], v[4],
                    AnalyticsRange.isPartial(start, g, today)));
        }
        long returned = count(repository.run("orders", repository.countFinished(shopId, "returnedAt", range)));
        List<Document> collected = repository.run("shipments", repository.codCollected(shopId, range));
        long cod = collected.isEmpty() ? 0 : num(collected.get(0), "collected");
        AnalyticsResponses.SalesTotals totals = new AnalyticsResponses.SalesTotals(total[0], total[1], total[2], total[3],
                total[4], Rates.divideHalfUp(total[2], total[0] - total[1]), returned,
                Rates.basisPoints(total[3], total[3] + returned), cod);
        return new AnalyticsResponses.Sales(range.from(), range.to(), g, buckets, totals, Instant.now(clock));
    }

    private AnalyticsResponses.TopProducts computeTop(String shopId, AnalyticsRange range, String level, String by, int n) {
        boolean byVariant = level.equals("variant");
        List<Document> rows = repository.run("orders", repository.topProducts(shopId, range, byVariant, by.equals("quantity"), n));
        // Current names, in case a product was renamed after the sale (snapshot names as the fallback).
        List<ObjectId> productIds = rows.stream().map(d -> d.getObjectId("productId")).filter(java.util.Objects::nonNull)
                .distinct().toList();
        Map<String, String> productNames = new HashMap<>();
        Map<String, String> variantNames = new HashMap<>();
        if (!productIds.isEmpty()) {
            for (Document p : repository.run("products", repository.productNames(shopId, productIds))) {
                productNames.put(p.getObjectId("_id").toHexString(), p.getString("name"));
                for (Document v : p.getList("variants", Document.class, List.of())) {
                    if (v.getObjectId("variantId") != null) {
                        variantNames.put(v.getObjectId("variantId").toHexString(), v.getString("name"));
                    }
                }
            }
        }
        List<AnalyticsResponses.TopProduct> result = new ArrayList<>();
        for (Document d : rows) {
            String productId = hex(d.get("productId"));
            String variantId = byVariant ? hex(d.get("_id")) : null;
            result.add(new AnalyticsResponses.TopProduct(productId,
                    productNames.getOrDefault(productId, d.getString("productName")), variantId,
                    byVariant ? variantNames.getOrDefault(variantId, d.getString("variantName")) : null,
                    byVariant ? d.getString("sku") : null, num(d, "quantity"), num(d, "revenue"), num(d, "orders")));
        }
        return new AnalyticsResponses.TopProducts(range.from(), range.to(), level, by, result, Instant.now(clock));
    }

    private AnalyticsResponses.Funnel computeFunnel(String shopId, AnalyticsRange range) {
        List<Document> rows = repository.run("orders", repository.funnel(shopId, range));
        Document d = rows.isEmpty() ? new Document() : rows.get(0);
        long created = num(d, "created");
        List<AnalyticsResponses.FunnelStep> steps = new ArrayList<>();
        steps.add(new AnalyticsResponses.FunnelStep("CREATED", created, Rates.basisPoints(created, created)));
        for (String status : List.of("CONFIRMED", "PACKED", "SHIPPED", "DELIVERED")) {
            long count = num(d, status.toLowerCase(Locale.ROOT));
            steps.add(new AnalyticsResponses.FunnelStep(status, count, Rates.basisPoints(count, created)));
        }
        return new AnalyticsResponses.Funnel(range.from(), range.to(), created, steps, num(d, "returned"),
                num(d, "cancelled"), num(d, "stillOpen"), Instant.now(clock));
    }

    private AnalyticsResponses.Sources computeSources(String shopId, AnalyticsRange range) {
        Map<String, Document> bySource = new HashMap<>();
        for (Document d : repository.run("orders", repository.sources(shopId, range))) {
            bySource.put(d.getString("_id"), d);
        }
        List<AnalyticsResponses.SourceRow> rows = new ArrayList<>();
        for (OrderSource source : OrderSource.values()) {
            Document d = bySource.getOrDefault(source.name(), new Document());
            rows.add(new AnalyticsResponses.SourceRow(source, num(d, "orders"), num(d, "sales"), num(d, "delivered"),
                    Rates.basisPoints(num(d, "delivered"), num(d, "notCancelled"))));
        }
        return new AnalyticsResponses.Sources(range.from(), range.to(), rows, Instant.now(clock));
    }

    private AnalyticsResponses.Returns computeReturns(String shopId, AnalyticsRange range) {
        List<AnalyticsResponses.ReasonRow> rows = new ArrayList<>();
        long afterDelivery = 0;
        long loss = 0;
        for (Document d : repository.run("returns", repository.returnsByReason(shopId, range))) {
            Document id = d.get("_id", Document.class);
            ReturnKind kind = ReturnKind.valueOf(id.getString("kind"));
            AnalyticsResponses.ReasonRow row = new AnalyticsResponses.ReasonRow(kind, ReturnReason.valueOf(id.getString("reason")),
                    num(d, "returns"), num(d, "units"), num(d, "damaged"), num(d, "loss"));
            rows.add(row);
            if (kind == ReturnKind.AFTER_DELIVERY) {
                afterDelivery += row.returns();
            }
            loss = Math.addExact(loss, row.loss());
        }
        rows.sort(java.util.Comparator.comparing(AnalyticsResponses.ReasonRow::returns).reversed()
                .thenComparing(r -> r.kind().name()).thenComparing(r -> r.reason().name()));
        long delivered = count(repository.run("orders", repository.countFinished(shopId, "deliveredAt", range)));
        long returned = count(repository.run("orders", repository.countFinished(shopId, "returnedAt", range)));
        return new AnalyticsResponses.Returns(range.from(), range.to(),
                new AnalyticsResponses.RateCount(returned, delivered + returned, Rates.basisPoints(returned, delivered + returned)),
                new AnalyticsResponses.RateCount(afterDelivery, delivered, Rates.basisPoints(afterDelivery, delivered)),
                rows, loss, Instant.now(clock));
    }

    private AnalyticsResponses.Couriers computeCouriers(String shopId, AnalyticsRange range) {
        List<AnalyticsResponses.CourierRow> rows = new ArrayList<>();
        for (Document d : repository.run("shipments", repository.couriers(shopId, range))) {
            long delivered = num(d, "delivered");
            long returned = num(d, "returned");
            Object avg = d.get("avgDeliveryMillis");
            // $avg returns a double; it is turned into whole hours here (not money).
            Long hours = avg instanceof Number n ? Math.round(n.doubleValue() / 3_600_000d) : null;
            rows.add(new AnalyticsResponses.CourierRow(CourierCode.valueOf(d.getString("_id")), delivered, returned,
                    Rates.basisPoints(delivered, delivered + returned), num(d, "codMismatches"), num(d, "collected"), hours));
        }
        rows.sort(java.util.Comparator.comparing(r -> r.provider().name()));
        return new AnalyticsResponses.Couriers(range.from(), range.to(), rows, Instant.now(clock));
    }

    // ==== Helpers ========================================================================

    @SuppressWarnings("unchecked")
    private <T> T cached(Key key, Callable<T> compute) {
        Cache cache = cacheManager.getCache(CacheConfig.ANALYTICS);
        if (cache == null) {
            return call(compute);
        }
        try {
            return (T) cache.get(key, compute);
        } catch (Cache.ValueRetrievalException e) {
            // Let our own errors (timeout → 503) through unchanged.
            if (e.getCause() instanceof RuntimeException re) {
                throw re;
            }
            throw e;
        }
    }

    private static <T> T call(Callable<T> compute) {
        try {
            return compute.call();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static LocalDate bucketOf(Document d) {
        Date start = d.getDate("_id");
        return AnalyticsRange.dhakaDay(start.toInstant());
    }

    private static long num(Document d, String field) {
        return d.get(field) instanceof Number n ? n.longValue() : 0L;
    }

    private static long count(List<Document> rows) {
        return rows.isEmpty() ? 0 : num(rows.get(0), "n");
    }

    private static String hex(Object id) {
        return id instanceof ObjectId o ? o.toHexString() : id == null ? null : id.toString();
    }

    private static String option(String value, String field, String fallback, String... allowed) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        String v = value.trim().toLowerCase(Locale.ROOT);
        for (String a : allowed) {
            if (a.equals(v)) {
                return v;
            }
        }
        throw new FieldValidationException(field, "must be one of " + String.join(", ", allowed));
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String value, String field, E fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            return Enum.valueOf(type, value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new FieldValidationException(field, "must be day, week or month");
        }
    }
}
