package com.sellerdesk.customer.dto;

import com.sellerdesk.customer.model.RiskFlagType;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Request for {@code PUT /api/v1/customers/{id}/risk-flag} (docs/modules/RISK.md §5). */
public record RiskFlagRequest(
        @NotNull RiskFlagType flag,
        @Size(max = 300) String reason) {
}
