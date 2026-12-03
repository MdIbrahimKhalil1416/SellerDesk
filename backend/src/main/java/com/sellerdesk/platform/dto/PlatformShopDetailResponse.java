package com.sellerdesk.platform.dto;

import com.sellerdesk.common.dto.AddressDto;
import com.sellerdesk.shop.model.ShopStatus;
import com.sellerdesk.subscription.dto.SubscriptionResponse;
import com.sellerdesk.subscription.model.LimitType;
import com.sellerdesk.subscription.model.Plan;
import java.time.Instant;
import java.util.Map;

/** Full platform view of a shop ({@code GET /api/v1/platform/shops/{shopId}}). */
public record PlatformShopDetailResponse(
        String id,
        String name,
        String phone,
        String email,
        AddressDto address,
        String facebookPageUrl,
        ShopStatus status,
        Instant createdAt,
        OwnerSummary owner,
        long staffCount,
        Plan plan,
        SubscriptionResponse subscription,
        Map<LimitType, Integer> usage,
        long productCount,
        long orderCount,
        Instant lastOrderAt,
        Instant suspendedAt,
        String suspendReason) {

    public record OwnerSummary(
            String id,
            String name,
            String email,
            Instant lastLoginAt) {
    }
}
