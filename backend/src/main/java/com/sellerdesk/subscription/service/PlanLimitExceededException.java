package com.sellerdesk.subscription.service;

import com.sellerdesk.common.error.AppException;
import com.sellerdesk.subscription.model.LimitType;
import com.sellerdesk.subscription.model.Plan;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;

/**
 * Thrown when a shop tries to create a guarded resource above its subscription plan limit
 * (HTTP 402 {@code PLAN_LIMIT_REACHED}, docs/modules/SUBSCRIPTION.md §7).
 */
public class PlanLimitExceededException extends AppException {

    public static final String CODE = "PLAN_LIMIT_REACHED";

    public PlanLimitExceededException(LimitType limitType, int limit, int used, Plan plan) {
        super(
                HttpStatus.PAYMENT_REQUIRED,
                CODE,
                messageFor(limitType, limit, used, plan),
                List.of(),
                Map.of(
                        "limitType", limitType.name(),
                        "limit", limit,
                        "used", used,
                        "plan", plan.name()));
    }

    private static String messageFor(LimitType limitType, int limit, int used, Plan plan) {
        return switch (limitType) {
            case ORDERS_PER_MONTH ->
                    "You have reached the %s plan limit of %d orders this month (%d used). Upgrade your plan to create more orders."
                            .formatted(plan.name(), limit, used);
            case ACTIVE_PRODUCTS ->
                    "You have %d active products; %s allows %d. Archive unused products or upgrade your plan to add more."
                            .formatted(used, plan.name(), limit);
            case STAFF_USERS ->
                    "You have %d staff members or pending invitations; %s allows %d. Upgrade your plan to invite or enable more staff."
                            .formatted(used, plan.name(), limit);
        };
    }
}
