package com.sellerdesk.customer.dto;

import com.sellerdesk.customer.model.RiskFlagType;
import com.sellerdesk.customer.model.RiskLevel;
import com.sellerdesk.customer.model.RiskRuleCode;
import java.time.Instant;
import java.util.List;

/** Customer risk score breakdown (docs/modules/RISK.md §5). */
public record RiskResponse(
        int score,
        RiskLevel level,
        List<Reason> reasons,
        RiskFlagType flag,
        Instant computedAt) {

    public record Reason(RiskRuleCode code, int weight, String text) {
    }
}
