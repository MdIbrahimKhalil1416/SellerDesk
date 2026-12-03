package com.sellerdesk.platform.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Body for {@code POST /api/v1/platform/shops/{shopId}/suspend}. */
public record SuspendShopRequest(
        @NotBlank(message = "reason is required")
        @Size(max = 300, message = "reason must be at most 300 characters")
        String reason) {
}
