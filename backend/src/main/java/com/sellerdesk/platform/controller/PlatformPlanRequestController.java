package com.sellerdesk.platform.controller;

import com.sellerdesk.common.config.OpenApiConfig;
import com.sellerdesk.common.dto.PageResponse;
import com.sellerdesk.platform.dto.ApproveRequestDto;
import com.sellerdesk.platform.dto.PlatformPlanRequestRow;
import com.sellerdesk.platform.dto.RejectRequestDto;
import com.sellerdesk.platform.service.PlatformShopService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Platform operator queue for plan upgrade approvals (docs/modules/PLATFORM.md §6). */
@Tag(name = "Platform Plan Requests", description = "Platform-admin upgrade approval queue")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
@RestController
@RequestMapping("/api/v1/platform/plan-requests")
@PreAuthorize("hasRole('PLATFORM_ADMIN')")
@RequiredArgsConstructor
public class PlatformPlanRequestController {

    private final PlatformShopService service;

    @Operation(summary = "List plan upgrade requests (oldest first; defaults to PENDING_APPROVAL)")
    @GetMapping
    public PageResponse<PlatformPlanRequestRow> list(
            @RequestParam(required = false) @Size(max = 30) String status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return service.listPlanRequests(status, page, size);
    }

    @Operation(summary = "Approve a pending upgrade request and activate/extend the target plan")
    @PostMapping("/{id}/approve")
    public PlatformPlanRequestRow approve(
            @PathVariable String id,
            @Valid @RequestBody(required = false) ApproveRequestDto body) {
        return service.approvePlanRequest(id, body == null ? null : body.note());
    }

    @Operation(summary = "Reject a pending upgrade request and trigger a mock refund")
    @PostMapping("/{id}/reject")
    public PlatformPlanRequestRow reject(
            @PathVariable String id,
            @Valid @RequestBody RejectRequestDto body) {
        return service.rejectPlanRequest(id, body.note());
    }
}
