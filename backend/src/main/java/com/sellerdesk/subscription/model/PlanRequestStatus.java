package com.sellerdesk.subscription.model;

/** Lifecycle of a shop owner's plan upgrade request. */
public enum PlanRequestStatus {
    PENDING_APPROVAL,
    APPROVED,
    REJECTED,
    PAYMENT_FAILED,
    CANCELLED
}
