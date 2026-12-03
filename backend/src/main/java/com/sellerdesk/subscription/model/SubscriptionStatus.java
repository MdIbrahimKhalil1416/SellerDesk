package com.sellerdesk.subscription.model;

/** Status of a shop's current subscription. */
public enum SubscriptionStatus {
    ACTIVE,
    /** Paid plan ran out and fell back to FREE; surfaced to the owner. */
    EXPIRED
}
