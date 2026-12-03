package com.sellerdesk.platform.dto;

import com.sellerdesk.shop.model.ShopStatus;
import com.sellerdesk.subscription.model.Plan;
import java.time.Instant;

/** Summary row in {@code GET /api/v1/platform/shops}. */
public record PlatformShopRow(
        String id,
        String name,
        String ownerEmail,
        String phone,
        ShopStatus status,
        Plan plan,
        Instant createdAt,
        int ordersThisMonth) {
}
