package com.sellerdesk.customer.model;

import java.util.List;

/** Named rules that contribute to a customer risk score or flag (docs/modules/RISK.md §3). */
public enum RiskRuleCode {
    RTO_RATE_HIGH,
    RTO_RATE_MEDIUM,
    CANCEL_RATE_HIGH,
    NEW_CUSTOMER,
    HIGH_COD,
    NO_ADVANCE_HIGH_COD,
    OPEN_ORDERS,
    RECENT_RETURN,
    FLAG_REQUIRE_ADVANCE,
    FLAG_BLOCKED;

    public static final List<RiskRuleCode> SCORED_RULES = List.of(
            RTO_RATE_HIGH,
            RTO_RATE_MEDIUM,
            CANCEL_RATE_HIGH,
            NEW_CUSTOMER,
            HIGH_COD,
            NO_ADVANCE_HIGH_COD,
            OPEN_ORDERS,
            RECENT_RETURN);
}
