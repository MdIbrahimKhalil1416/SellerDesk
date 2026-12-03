package com.sellerdesk.platform.controller;

import com.sellerdesk.common.config.OpenApiConfig;
import com.sellerdesk.common.dto.PageResponse;
import com.sellerdesk.common.error.ApiError;
import com.sellerdesk.platform.dto.ChangePlanRequest;
import com.sellerdesk.platform.dto.PlatformShopDetailResponse;
import com.sellerdesk.platform.dto.PlatformShopRow;
import com.sellerdesk.platform.dto.SuspendShopRequest;
import com.sellerdesk.platform.service.PlatformShopService;
import com.sellerdesk.subscription.dto.SubscriptionResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Platform operator directory and controls for shops (docs/modules/PLATFORM.md §6). */
@Tag(name = "Platform Shops", description = "Platform-admin shop directory, suspension, and plan overrides")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
@RestController
@RequestMapping("/api/v1/platform/shops")
@PreAuthorize("hasRole('PLATFORM_ADMIN')")
@RequiredArgsConstructor
public class PlatformShopController {

    private final PlatformShopService service;

    @Operation(summary = "List shops across the platform")
    @ApiResponse(responseCode = "403", description = "PLATFORM_ADMIN only", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @GetMapping
    public PageResponse<PlatformShopRow> list(
            @RequestParam(required = false) @Size(max = 20) String status,
            @RequestParam(required = false) @Size(max = 20) String plan,
            @RequestParam(required = false) @Size(max = 100) String q,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return service.listShops(status, plan, q, page, size);
    }

    @Operation(summary = "Get shop profile, owner summary, subscription and counts")
    @ApiResponse(responseCode = "404", description = "NOT_FOUND", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @GetMapping("/{shopId}")
    public PlatformShopDetailResponse detail(@PathVariable String shopId) {
        return service.getShop(shopId);
    }

    @Operation(summary = "Suspend a shop and revoke all active tokens of its users")
    @PostMapping("/{shopId}/suspend")
    public PlatformShopDetailResponse suspend(
            @PathVariable String shopId,
            @Valid @RequestBody SuspendShopRequest request) {
        return service.suspendShop(shopId, request.reason()).shop();
    }

    @Operation(summary = "Re-activate a suspended shop")
    @PostMapping("/{shopId}/activate")
    public PlatformShopDetailResponse activate(@PathVariable String shopId) {
        return service.activateShop(shopId).shop();
    }

    @Operation(summary = "Override a shop's subscription plan (up or down)")
    @PutMapping("/{shopId}/plan")
    public SubscriptionResponse changePlan(
            @PathVariable String shopId,
            @Valid @RequestBody ChangePlanRequest request) {
        return service.changePlan(shopId, request);
    }
}
