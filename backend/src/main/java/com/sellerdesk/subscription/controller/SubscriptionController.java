package com.sellerdesk.subscription.controller;

import com.sellerdesk.common.config.OpenApiConfig;
import com.sellerdesk.common.dto.PageResponse;
import com.sellerdesk.common.error.ApiError;
import com.sellerdesk.subscription.dto.PlanOptionResponse;
import com.sellerdesk.subscription.dto.PlanRequestResponse;
import com.sellerdesk.subscription.dto.SubscriptionResponse;
import com.sellerdesk.subscription.dto.UpgradeRequestDto;
import com.sellerdesk.subscription.service.SubscriptionService;
import com.sellerdesk.subscription.service.SubscriptionService.UpgradeRequestResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Shop-side subscription plan, usage, and upgrade-request endpoints
 * (docs/modules/SUBSCRIPTION.md §7).
 */
@Tag(name = "Subscription", description = "Shop plan, metered usage, and upgrade requests")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
@RestController
@RequestMapping("/api/v1/subscription")
@RequiredArgsConstructor
public class SubscriptionController {

    private final SubscriptionService subscriptionService;

    @Operation(summary = "Get current subscription plan, limits and usage")
    @ApiResponse(responseCode = "200", description = "Current shop subscription and metered usage")
    @PreAuthorize("hasAnyRole('SHOP_OWNER','MODERATOR','PACKER','ACCOUNTANT')")
    @GetMapping
    public SubscriptionResponse current() {
        return subscriptionService.getCurrent();
    }

    @Operation(summary = "List available subscription plans and limits")
    @ApiResponse(responseCode = "200", description = "Plan catalog")
    @PreAuthorize("hasAnyRole('SHOP_OWNER','MODERATOR','PACKER','ACCOUNTANT')")
    @GetMapping("/plans")
    public List<PlanOptionResponse> plans() {
        return subscriptionService.listPlans();
    }

    @Operation(summary = "Request a plan upgrade",
            description = "Owner only. Idempotent by requestId: repeated UUID returns 200 with existing request.")
    @ApiResponse(responseCode = "201", description = "Upgrade requested and payment captured")
    @ApiResponse(responseCode = "200", description = "Idempotent replay of existing upgrade request")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "402", description = "PAYMENT_FAILED", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "403", description = "FORBIDDEN (owner only)", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "409", description = "PLAN_REQUEST_PENDING", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @PreAuthorize("hasRole('SHOP_OWNER')")
    @PostMapping("/upgrade-requests")
    public ResponseEntity<PlanRequestResponse> requestUpgrade(@Valid @RequestBody UpgradeRequestDto body) {
        UpgradeRequestResult result = subscriptionService.requestUpgrade(body);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.request());
    }

    @Operation(summary = "List shop plan upgrade requests (newest first)")
    @ApiResponse(responseCode = "403", description = "FORBIDDEN (owner only)", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @PreAuthorize("hasRole('SHOP_OWNER')")
    @GetMapping("/upgrade-requests")
    public PageResponse<PlanRequestResponse> listUpgradeRequests(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return subscriptionService.listUpgradeRequests(page, size);
    }

    @Operation(summary = "Cancel a pending upgrade request and refund the mock payment")
    @ApiResponse(responseCode = "404", description = "PLAN_REQUEST_NOT_FOUND", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "409", description = "PLAN_REQUEST_NOT_PENDING", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @PreAuthorize("hasRole('SHOP_OWNER')")
    @PostMapping("/upgrade-requests/{id}/cancel")
    public PlanRequestResponse cancelUpgradeRequest(@PathVariable String id) {
        return subscriptionService.cancelUpgradeRequest(id);
    }
}
