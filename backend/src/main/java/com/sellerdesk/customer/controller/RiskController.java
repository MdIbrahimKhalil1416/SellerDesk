package com.sellerdesk.customer.controller;

import com.sellerdesk.common.config.OpenApiConfig;
import com.sellerdesk.common.error.ApiError;
import com.sellerdesk.customer.dto.CustomerResponse;
import com.sellerdesk.customer.dto.RiskFlagRequest;
import com.sellerdesk.customer.dto.RiskPreviewRequest;
import com.sellerdesk.customer.dto.RiskResponse;
import com.sellerdesk.customer.service.CustomerService;
import com.sellerdesk.customer.service.RiskService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Customer risk scoring and manual owner override flags (docs/modules/RISK.md §5).
 * Shop always comes from the JWT.
 */
@Tag(name = "Customer risk", description = "Rule-based customer risk score and owner override flags")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class RiskController {

    private final RiskService riskService;
    private final CustomerService customerService;

    @Operation(summary = "Preview order risk", description = "Read-only score for an existing customer or phone in this shop.")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "404", description = "NOT_FOUND (unknown customerId or of another shop)", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @PostMapping("/risk/preview")
    @PreAuthorize("hasAuthority('ORDER_CREATE')")
    public RiskResponse preview(@Valid @RequestBody RiskPreviewRequest request) {
        return riskService.preview(request);
    }

    @Operation(summary = "Get customer risk score")
    @ApiResponse(responseCode = "404", description = "NOT_FOUND", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @GetMapping("/customers/{id}/risk")
    @PreAuthorize("hasAuthority('CUSTOMER_VIEW')")
    public RiskResponse customerRisk(@PathVariable String id) {
        return riskService.forCustomer(id);
    }

    @Operation(summary = "Set or clear customer risk flag", description = "Owner only. Audited.")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "403", description = "FORBIDDEN (shop owner only)", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "404", description = "NOT_FOUND", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @PutMapping("/customers/{id}/risk-flag")
    @PreAuthorize("hasRole('SHOP_OWNER')")
    public CustomerResponse setRiskFlag(@PathVariable String id, @Valid @RequestBody RiskFlagRequest request) {
        return customerService.setRiskFlag(id, request);
    }
}
