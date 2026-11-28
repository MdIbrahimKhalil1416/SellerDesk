package com.sellerdesk.returns.model;

/** Why the items came back. {@code OTHER} needs {@code notes}. */
public enum ReturnReason {
    CUSTOMER_REFUSED("Customer refused"),
    UNREACHABLE("Customer unreachable"),
    WRONG_ITEM("Wrong item"),
    DAMAGED("Damaged"),
    OTHER("Other");

    private final String label;

    ReturnReason(String label) {
        this.label = label;
    }

    /** For the order's status history, e.g. {@code "Customer refused"}. */
    public String label() {
        return label;
    }
}
