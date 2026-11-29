package com.sellerdesk.analytics.dto;

import com.sellerdesk.analytics.service.AnalyticsRange;
import com.sellerdesk.cod.dto.CodResponses;
import com.sellerdesk.courier.model.CourierCode;
import com.sellerdesk.order.model.OrderSource;
import com.sellerdesk.returns.model.ReturnKind;
import com.sellerdesk.returns.model.ReturnReason;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Analytics responses (docs/API.md §9b, docs/modules/ANALYTICS.md §2). Money in integer poisha;
 * rates in basis points (10000 = 100 %), {@code null} when there is nothing to divide by. Dates
 * are Dhaka days. Immutable records, so a cached instance can be shared safely.
 */
public final class AnalyticsResponses {

    private AnalyticsResponses() {
    }

    public record Sales(LocalDate from, LocalDate to, AnalyticsRange.Granularity granularity, List<SalesBucket> buckets,
                        SalesTotals totals, Instant computedAt) {
    }

    /** @param partial the bucket contains today, so it is not finished yet */
    public record SalesBucket(LocalDate start, long orders, long cancelled, long sales, long deliveredOrders,
                              long deliveredRevenue, boolean partial) {
    }

    /**
     * @param averageOrderValue sales / orders not cancelled, rounded half up
     * @param returnedOrders    orders that became RETURNED in the range
     * @param deliveryRate      delivered / (delivered + returned), orders finished in the range
     * @param codCollected      COD the couriers collected on shipments delivered in the range
     */
    public record SalesTotals(long orders, long cancelled, long sales, long deliveredOrders, long deliveredRevenue,
                              long averageOrderValue, long returnedOrders, Integer deliveryRate, long codCollected) {
    }

    public record TopProducts(LocalDate from, LocalDate to, String level, String by, List<TopProduct> rows,
                              Instant computedAt) {
    }

    /** {@code variantId}, {@code variantName}, {@code sku} only on the variant level. */
    public record TopProduct(String productId, String productName, String variantId, String variantName, String sku,
                             long quantity, long revenue, long orders) {
    }

    public record Funnel(LocalDate from, LocalDate to, long created, List<FunnelStep> steps, long returned,
                         long cancelledBeforeShipping, long stillOpen, Instant computedAt) {
    }

    /** @param rate count / created */
    public record FunnelStep(String status, long count, Integer rate) {
    }

    public record Sources(LocalDate from, LocalDate to, List<SourceRow> rows, Instant computedAt) {
    }

    /** @param deliveryRate delivered / orders not cancelled */
    public record SourceRow(OrderSource source, long orders, long sales, long delivered, Integer deliveryRate) {
    }

    public record Returns(LocalDate from, LocalDate to, RateCount rto, RateCount afterDelivery, List<ReasonRow> byReason,
                          long totalLoss, Instant computedAt) {
    }

    /** {@code count / base}: e.g. RTO = returned / (delivered + returned) orders finished in the range. */
    public record RateCount(long count, long base, Integer rate) {
    }

    public record ReasonRow(ReturnKind kind, ReturnReason reason, long returns, long units, long damaged, long loss) {
    }

    public record Couriers(LocalDate from, LocalDate to, List<CourierRow> rows, Instant computedAt) {
    }

    /** @param averageDeliveryHours booking → delivered, delivered shipments only; null if none */
    public record CourierRow(CourierCode provider, long delivered, long returned, Integer successRate, long codMismatches,
                             long collected, Long averageDeliveryHours) {
    }

    /** "Now" numbers, not range-based. */
    public record Stock(long low, long out, Instant computedAt) {
    }

    public record CodOutstanding(List<CodResponses.Outstanding> couriers, long total, Instant computedAt) {
    }

    /** Headline numbers: each from the same code (and cache entry) as its detail endpoint. */
    public record Overview(LocalDate from, LocalDate to, long orders, long sales, long deliveredRevenue,
                           long averageOrderValue, Integer deliveryRate, Integer rtoRate, Integer courierSuccessRate,
                           long codOutstanding, long lowStock, long outOfStock, Instant computedAt) {
    }
}
