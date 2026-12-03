package com.sellerdesk.customer.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Request for {@code POST /api/v1/risk/preview} (docs/modules/RISK.md §5). */
public record RiskPreviewRequest(
        @Size(max = 60) String customerId,
        @Size(max = 30) String phone,
        @NotNull @Min(0) Long codAmount,
        @NotNull @Min(0) Long advancePaid) {
}
