package com.sellerdesk.order.model;

import com.sellerdesk.customer.model.RiskFlagType;
import com.sellerdesk.customer.model.RiskLevel;
import com.sellerdesk.customer.model.RiskRuleCode;
import java.util.List;

/**
 * Immutable risk snapshot recorded on {@link Order} at creation time (docs/modules/RISK.md §4.2).
 */
public record RiskSnapshot(
        int score,
        RiskLevel level,
        List<ReasonEntry> reasons,
        RiskFlagType flag,
        String rulesVersion) {

    public record ReasonEntry(RiskRuleCode code, int weight) {
    }
}
