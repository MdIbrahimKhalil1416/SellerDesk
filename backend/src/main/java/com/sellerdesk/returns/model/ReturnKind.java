package com.sellerdesk.returns.model;

/** Decided by the server from the order's status when the return is created. */
public enum ReturnKind {
    /** Return to origin: the order was {@code SHIPPED} and never reached the customer. */
    RTO,
    /** The order was {@code DELIVERED}; the customer sends items back. */
    AFTER_DELIVERY
}
