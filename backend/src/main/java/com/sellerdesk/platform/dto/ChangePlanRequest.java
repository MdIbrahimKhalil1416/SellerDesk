package com.sellerdesk.platform.dto;

import com.sellerdesk.subscription.model.Plan;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Body for {@code PUT /api/v1/platform/shops/{shopId}/plan}. */
public record ChangePlanRequest(
        @NotNull(message = "plan is required")
        Plan plan,
        @Min(value = 1, message = "periodDays must be at least 1")
        @Max(value = 3650, message = "periodDays must be at most 3650")
        Integer periodDays,
        @NotBlank(message = "note is required")
        @Size(max = 300, message = "note must be at most 300 characters")
        String note) {
}
