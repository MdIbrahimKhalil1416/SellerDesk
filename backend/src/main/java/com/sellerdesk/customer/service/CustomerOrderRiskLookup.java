package com.sellerdesk.customer.service;

import java.time.Instant;

/**
 * Read-only query over a shop's own orders for risk scoring (docs/modules/RISK.md §3).
 * Implemented by the {@code order} module so {@code customer} never depends on {@code order}.
 */
public interface CustomerOrderRiskLookup {

    record Signals(long openOrders, Instant latestRecentReturnAt) {
        public static final Signals EMPTY = new Signals(0, null);
    }

    Signals countSignals(String shopId, String customerId, Instant returnedSince);
}
