package com.sellerdesk.platform.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Body for {@code POST /api/v1/platform/plan-requests/{id}/reject}. */
public record RejectRequestDto(
        @NotBlank(message = "note is required")
        @Size(max = 300, message = "note must be at most 300 characters")
        String note) {
}
