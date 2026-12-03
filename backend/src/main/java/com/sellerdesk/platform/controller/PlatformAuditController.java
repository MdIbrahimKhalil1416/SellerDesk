package com.sellerdesk.platform.controller;

import com.sellerdesk.common.config.OpenApiConfig;
import com.sellerdesk.common.dto.PageResponse;
import com.sellerdesk.platform.dto.PlatformAuditLogResponse;
import com.sellerdesk.platform.service.PlatformShopService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Platform-wide audit log viewer including client IP (docs/modules/PLATFORM.md §6). */
@Tag(name = "Platform Audit", description = "Platform-admin cross-scope audit log viewer")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
@RestController
@RequestMapping("/api/v1/platform/audit-logs")
@PreAuthorize("hasRole('PLATFORM_ADMIN')")
@RequiredArgsConstructor
public class PlatformAuditController {

    private final PlatformShopService service;

    @Operation(summary = "List audit logs across SHOP and PLATFORM scopes (includes client IP)")
    @GetMapping
    public PageResponse<PlatformAuditLogResponse> list(
            @RequestParam(required = false) @Size(max = 50) String shopId,
            @RequestParam(required = false) @Size(max = 20) String scope,
            @RequestParam(required = false) @Size(max = 50) String action,
            @RequestParam(required = false) @Size(max = 10) String from,
            @RequestParam(required = false) @Size(max = 10) String to,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "50") @Min(1) @Max(100) int size) {
        return service.listAuditLogs(shopId, scope, action, from, to, page, size);
    }
}
