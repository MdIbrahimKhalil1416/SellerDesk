package com.sellerdesk.profit.service;

import com.sellerdesk.analytics.service.AnalyticsRange;
import com.sellerdesk.common.config.CacheConfig;
import com.sellerdesk.common.error.FieldValidationException;
import com.sellerdesk.common.security.CurrentUser;
import com.sellerdesk.expense.model.ExpenseCategory;
import com.sellerdesk.profit.dto.ProfitResponses;
import com.sellerdesk.profit.repository.ProfitQueryRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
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
 * Profit, margins and expense totals (docs/modules/PROFIT.md). Read-only.
 *
 * <p>The shop is always {@link CurrentUser#shopId()} and is <b>part of every cache key</b>, with the
 * shop's {@link ProfitCacheGenerations generation}: an expense write makes the shop's old entries
 * unreachable at once; order, return and fee changes show up within the 2-minute TTL.
 */
@Service
@RequiredArgsConstructor
public class ProfitService {

    public static final int MAX_PRODUCTS = 50;
    public static final int DEFAULT_PRODUCTS = 20;

    private final ProfitQueryRepository repository;
    private final ProfitCacheGenerations generations;
    private final CurrentUser currentUser;
    private final CacheManager cacheManager;
    private final Clock clock;

    /** The cache key: shop + generation + endpoint + range + options. */
    record Key(String shopId, long generation, String endpoint, LocalDate from, LocalDate to, String options) {
    }

    // ==== Endpoints ======================================================================

    public ProfitResponses.Summary summary(String from, String to) {
        AnalyticsRange range = AnalyticsRange.parse(from, to, clock);
        String shopId = currentUser.shopId();
        return cached(key(shopId, "summary", range, ""), () -> computeSummary(shopId, range));
    }

    public ProfitResponses.Products products(String from, String to, String level, String sort, Integer limit) {
        AnalyticsRange range = AnalyticsRange.parse(from, to, clock);
        String lvl = option(level, "level", "product", "product", "variant");
        String by = option(sort, "sort", "grossProfit", "grossProfit", "revenue", "margin");
        int n = limit == null ? DEFAULT_PRODUCTS : limit;
        if (n < 1 || n > MAX_PRODUCTS) {
            throw new FieldValidationException("limit", "must be 1 to " + MAX_PRODUCTS);
        }
        String shopId = currentUser.shopId();
        return cached(key(shopId, "products", range, lvl + ":" + by + ":" + n), () -> computeProducts(shopId, range, lvl, by, n));
    }

    public ProfitResponses.ExpensesByCategory expensesByCategory(String from, String to) {
        AnalyticsRange range = AnalyticsRange.parse(from, to, clock);
        String shopId = currentUser.shopId();
        return cached(key(shopId, "expenses", range, ""), () -> computeExpenses(shopId, range));
    }

    public ProfitResponses.ExcludedOrderPage excludedOrders(String from, String to, String reason, int page, int size) {
        AnalyticsRange range = AnalyticsRange.parse(from, to, clock);
        ProfitResponses.Reason r = excludedReason(reason);
        String shopId = currentUser.shopId();
        return cached(key(shopId, "excluded", range, r + ":" + page + ":" + size), () -> {
            ProfitQueryRepository.ExcludedPage result = repository.excludedOrders(shopId, range, r, page, size);
            int totalPages = (int) ((result.total() + size - 1) / size);
            return new ProfitResponses.ExcludedOrderPage(range.from(), range.to(), Instant.now(clock), result.rows(),
                    page, size, result.total(), totalPages);
        });
    }

    // ==== Computation ====================================================================

    private ProfitResponses.Summary computeSummary(String shopId, AnalyticsRange range) {
        long expenses = 0;
        for (Document d : repository.expensesByCategory(shopId, range)) {
            expenses = Math.addExact(expenses, ((Number) d.get("total")).longValue());
        }
        return ProfitCalculator.summary(range.from(), range.to(), Instant.now(clock), includesToday(range),
                repository.deliveredGroups(shopId, range), repository.returnFacts(shopId, range), expenses,
                repository.pendingReturns(shopId));
    }

    private ProfitResponses.Products computeProducts(String shopId, AnalyticsRange range, String level, String by, int limit) {
        boolean variant = "variant".equals(level);
        List<ProfitResponses.ProductRow> rows = new ArrayList<>();
        for (Document d : repository.productRows(shopId, range, level, true)) {
            long revenue = ((Number) d.get("revenue")).longValue();
            long cost = ((Number) d.get("cost")).longValue();
            long gross = Math.subtractExact(revenue, cost);
            rows.add(new ProfitResponses.ProductRow(hex(d.get("productId")), variant ? hex(d.get("_id")) : null,
                    d.getString("name"), variant ? d.getString("variantName") : null, variant ? d.getString("sku") : null,
                    ((Number) d.get("quantity")).longValue(), revenue, cost, gross,
                    ProfitCalculator.marginBasisPoints(gross, revenue)));
        }
        Comparator<ProfitResponses.ProductRow> order = switch (by) {
            case "revenue" -> Comparator.comparingLong(ProfitResponses.ProductRow::revenue).reversed();
            case "margin" -> Comparator.comparing((ProfitResponses.ProductRow r) ->
                    r.marginBasisPoints() == null ? Integer.MIN_VALUE : r.marginBasisPoints()).reversed();
            default -> Comparator.comparingLong(ProfitResponses.ProductRow::grossProfit).reversed();
        };
        // Ties: the id, so the order never changes between calls.
        rows.sort(order.thenComparing(r -> variant ? r.variantId() : r.productId()));
        List<ProfitResponses.UncostedRow> uncosted = new ArrayList<>();
        for (Document d : repository.productRows(shopId, range, level, false)) {
            uncosted.add(new ProfitResponses.UncostedRow(hex(d.get("productId")), variant ? hex(d.get("_id")) : null,
                    d.getString("name"), variant ? d.getString("variantName") : null, variant ? d.getString("sku") : null,
                    ((Number) d.get("quantity")).longValue(), ((Number) d.get("revenue")).longValue()));
        }
        uncosted.sort(Comparator.comparingLong(ProfitResponses.UncostedRow::excludedRevenue).reversed()
                .thenComparing(r -> variant ? r.variantId() : r.productId()));
        return new ProfitResponses.Products(range.from(), range.to(), Instant.now(clock), level, by,
                rows.subList(0, Math.min(limit, rows.size())), uncosted);
    }

    private ProfitResponses.ExpensesByCategory computeExpenses(String shopId, AnalyticsRange range) {
        Map<ExpenseCategory, long[]> byCategory = new EnumMap<>(ExpenseCategory.class);
        for (ExpenseCategory c : ExpenseCategory.values()) {
            byCategory.put(c, new long[2]);
        }
        for (Document d : repository.expensesByCategory(shopId, range)) {
            long[] t = byCategory.get(ExpenseCategory.valueOf(d.getString("_id")));
            t[0] = ((Number) d.get("total")).longValue();
            t[1] = ((Number) d.get("count")).longValue();
        }
        List<ProfitResponses.CategoryTotal> categories = new ArrayList<>();
        long total = 0;
        long count = 0;
        for (Map.Entry<ExpenseCategory, long[]> e : byCategory.entrySet()) {
            categories.add(new ProfitResponses.CategoryTotal(e.getKey(), e.getValue()[0], e.getValue()[1]));
            total = Math.addExact(total, e.getValue()[0]);
            count += e.getValue()[1];
        }
        return new ProfitResponses.ExpensesByCategory(range.from(), range.to(), Instant.now(clock), categories, total, count);
    }

    // ==== Helpers ========================================================================

    private Key key(String shopId, String endpoint, AnalyticsRange range, String options) {
        return new Key(shopId, generations.current(shopId), endpoint, range.from(), range.to(), options);
    }

    private boolean includesToday(AnalyticsRange range) {
        LocalDate today = LocalDate.now(clock.withZone(AnalyticsRange.ZONE));
        return !today.isBefore(range.from()) && !today.isAfter(range.to());
    }

    @SuppressWarnings("unchecked")
    private <T> T cached(Key key, Callable<T> compute) {
        Cache cache = cacheManager.getCache(CacheConfig.PROFIT);
        try {
            if (cache == null) {
                return compute.call();
            }
            return (T) cache.get(key, compute);
        } catch (Cache.ValueRetrievalException e) {
            // Let our own errors (timeout → 503) through unchanged.
            if (e.getCause() instanceof RuntimeException re) {
                throw re;
            }
            throw e;
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String hex(Object id) {
        return id instanceof ObjectId o ? o.toHexString() : id == null ? null : id.toString();
    }

    private static ProfitResponses.Reason excludedReason(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return switch (value.trim().toUpperCase(Locale.ROOT)) {
            case "COST_UNKNOWN" -> ProfitResponses.Reason.COST_UNKNOWN;
            case "FEES_UNKNOWN" -> ProfitResponses.Reason.FEES_UNKNOWN;
            default -> throw new FieldValidationException("reason", "must be COST_UNKNOWN or FEES_UNKNOWN");
        };
    }

    private static String option(String value, String field, String fallback, String... allowed) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        String v = value.trim();
        for (String a : allowed) {
            if (a.equalsIgnoreCase(v)) {
                return a;
            }
        }
        throw new FieldValidationException(field, "must be one of " + String.join(", ", allowed));
    }
}
