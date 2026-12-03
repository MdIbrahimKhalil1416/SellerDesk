package com.sellerdesk.platform.dto;

import com.sellerdesk.subscription.model.Plan;
import java.time.Instant;
import java.util.Map;

/** Platform-wide aggregate metrics ({@code GET /api/v1/platform/stats}). */
public record PlatformStatsResponse(
        ShopCounts shops,
        Map<Plan, Long> plans,
        long ordersThisMonth,
        long ordersToday,
        long newShopsLast30Days,
        long pendingPlanRequests,
        Instant computedAt) {

    public record ShopCounts(long total, long active, long suspended) {
    }
}
