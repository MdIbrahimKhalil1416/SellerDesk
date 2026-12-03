package com.sellerdesk.platform.controller;

import com.sellerdesk.common.config.OpenApiConfig;
import com.sellerdesk.platform.dto.PlatformStatsResponse;
import com.sellerdesk.platform.service.PlatformStatsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Platform-wide aggregate metrics (cached 5 minutes, docs/modules/PLATFORM.md §6). */
@Tag(name = "Platform Stats", description = "Platform-wide aggregate counts")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
@RestController
@RequestMapping("/api/v1/platform/stats")
@PreAuthorize("hasRole('PLATFORM_ADMIN')")
@RequiredArgsConstructor
public class PlatformStatsController {

    private final PlatformStatsService statsService;

    @Operation(summary = "Get platform-wide aggregate statistics")
    @GetMapping
    public PlatformStatsResponse stats() {
        return statsService.stats();
    }
}
