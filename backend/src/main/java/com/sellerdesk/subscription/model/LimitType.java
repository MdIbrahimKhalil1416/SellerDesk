package com.sellerdesk.subscription.model;

/** Metered resources enforced by {@link com.sellerdesk.subscription.service.PlanLimitGuard}. */
public enum LimitType {
    ORDERS_PER_MONTH,
    ACTIVE_PRODUCTS,
    STAFF_USERS
}
