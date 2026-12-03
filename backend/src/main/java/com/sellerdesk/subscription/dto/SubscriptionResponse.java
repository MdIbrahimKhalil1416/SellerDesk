package com.sellerdesk.subscription.dto;

import com.sellerdesk.subscription.model.LimitType;
import com.sellerdesk.subscription.model.Plan;
import com.sellerdesk.subscription.model.SubscriptionStatus;
import java.time.Instant;
import java.util.Map;

/** Current subscription overview for the authenticated shop (docs/modules/SUBSCRIPTION.md §7). */
public record SubscriptionResponse(
        Plan plan,
        SubscriptionStatus status,
        Instant currentPeriodStart,
        Instant currentPeriodEnd,
        Map<LimitType, Integer> limits,
        Map<LimitType, Integer> usage,
        PlanRequestResponse pendingRequest) {
}
