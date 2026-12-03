package com.sellerdesk.subscription.dto;

import com.sellerdesk.order.service.OrderRules;
import com.sellerdesk.subscription.model.Plan;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** Request body for {@code POST /api/v1/subscription/upgrade-requests}. */
public record UpgradeRequestDto(
        @NotBlank(message = "requestId is required")
        @Pattern(regexp = OrderRules.UUID_REGEX, message = "requestId must be a valid UUID")
        String requestId,
        @NotNull(message = "toPlan is required")
        Plan toPlan) {
}
