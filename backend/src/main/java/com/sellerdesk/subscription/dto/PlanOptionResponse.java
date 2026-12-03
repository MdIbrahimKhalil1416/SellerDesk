package com.sellerdesk.subscription.dto;

import com.sellerdesk.subscription.model.LimitType;
import com.sellerdesk.subscription.model.Plan;
import java.util.Map;

/** Catalog item returned by {@code GET /api/v1/subscription/plans}. */
public record PlanOptionResponse(
        Plan plan,
        long price,
        Map<LimitType, Integer> limits) {
}
