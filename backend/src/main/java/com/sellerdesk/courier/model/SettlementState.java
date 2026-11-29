package com.sellerdesk.courier.model;

/** Where a finished shipment stands for COD reconciliation (docs/modules/COD.md §2). */
public enum SettlementState {
    /** Finished, all fees known: can be put into a settlement. */
    OPEN,
    /** In a settlement: its money fields are locked. */
    IN_SETTLEMENT
}
