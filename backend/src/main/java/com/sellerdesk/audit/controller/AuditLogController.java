package com.sellerdesk.audit.controller;

import com.sellerdesk.audit.dto.AuditActionOption;
import com.sellerdesk.audit.dto.AuditLogResponse;
import com.sellerdesk.audit.service.AuditLogService;
import com.sellerdesk.common.config.OpenApiConfig;
import com.sellerdesk.common.dto.PageResponse;
import com.sellerdesk.common.error.ApiError;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Owner-only read endpoints for the shop audit log (docs/modules/AUDIT.md §7).
 * Append-only: no POST, PUT, PATCH or DELETE endpoints exist.
 */
@Tag(name = "Audit logs", description = "Owner-only append-only activity log for the shop")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
@RestController
@RequestMapping("/api/v1/audit-logs")
@RequiredArgsConstructor
@PreAuthorize("hasRole('SHOP_OWNER')")
public class AuditLogController {

    private final AuditLogService service;

    @Operation(summary = "List shop audit logs", description = "Newest first. Date range uses Asia/Dhaka days (default last 30 days, max 366 days).")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "403", description = "FORBIDDEN (shop owner only)", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @GetMapping
    public PageResponse<AuditLogResponse> list(
            @RequestParam(required = false) @Size(max = 10) String from,
            @RequestParam(required = false) @Size(max = 10) String to,
            @RequestParam(required = false) @Size(max = 50) String action,
            @RequestParam(required = false) @Size(max = 50) String actorId,
            @RequestParam(required = false) @Size(max = 40) String targetType,
            @RequestParam(required = false) @Size(max = 60) String targetId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "50") @Min(1) @Max(100) int size) {
        return service.list(from, to, action, actorId, targetType, targetId, page, size);
    }

    @Operation(summary = "List audit action filter options")
    @GetMapping("/actions")
    public List<AuditActionOption> actions() {
        return service.actions();
    }
}
