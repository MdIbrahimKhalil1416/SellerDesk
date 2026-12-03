package com.sellerdesk.platform.dto;

import jakarta.validation.constraints.Size;

/** Optional body for {@code POST /api/v1/platform/plan-requests/{id}/approve}. */
public record ApproveRequestDto(
        @Size(max = 300, message = "note must be at most 300 characters")
        String note) {
}
