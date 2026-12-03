package com.sellerdesk.customer.model;

/** Manual owner override flag on a customer (docs/modules/RISK.md §3.1). */
public enum RiskFlagType {
    NONE,
    REQUIRE_ADVANCE,
    BLOCKED
}
