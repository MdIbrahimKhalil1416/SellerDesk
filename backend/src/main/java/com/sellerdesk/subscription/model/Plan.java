package com.sellerdesk.subscription.model;

/** Subscription tiers ordered from lowest to highest. */
public enum Plan {
    FREE(0),
    STARTER(1),
    PRO(2);

    private final int rank;

    Plan(int rank) {
        this.rank = rank;
    }

    public boolean isHigherThan(Plan other) {
        return other != null && this.rank > other.rank;
    }
}
