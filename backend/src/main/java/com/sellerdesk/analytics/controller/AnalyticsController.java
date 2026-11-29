package com.sellerdesk.analytics.controller;

import com.sellerdesk.analytics.dto.AnalyticsResponses;
import com.sellerdesk.analytics.service.AnalyticsService;
import com.sellerdesk.common.config.OpenApiConfig;
import com.sellerdesk.common.error.ApiError;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Analytics (docs/API.md §9b, docs/modules/ANALYTICS.md §5). Read-only, {@code ANALYTICS_VIEW}.
 * {@code from} / {@code to}: Dhaka days {@code YYYY-MM-DD}, both inclusive, both or neither
 * (neither = the last 30 days), at most 366 days. Money in poisha, rates in basis points.
 */
@Tag(name = "Analytics", description = "Sales, products, funnel, sources, returns, couriers, COD and stock numbers")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
@RestController
@RequestMapping("/api/v1/analytics")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('ANALYTICS_VIEW')")
public class AnalyticsController {

    private final AnalyticsService service;

    @Operation(summary = "Headline numbers for a range")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED (dates, range)", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @GetMapping("/overview")
    public AnalyticsResponses.Overview overview(@RequestParam(required = false) @Size(max = 10) String from,
                                                @RequestParam(required = false) @Size(max = 10) String to) {
        return service.overview(from, to);
    }

    @Operation(summary = "Sales and orders per day / week / month", description = "Sales: orders created in the range, not "
            + "cancelled. Delivered revenue: orders delivered in the range. day: at most 92 days. Weeks start on Saturday.")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "503", description = "ANALYTICS_TIMEOUT: try a shorter range", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @GetMapping("/sales")
    public AnalyticsResponses.Sales sales(@RequestParam(required = false) @Size(max = 10) String from,
                                          @RequestParam(required = false) @Size(max = 10) String to,
                                          @Parameter(description = "day (default), week or month")
                                          @RequestParam(required = false) @Size(max = 10) String granularity) {
        return service.sales(from, to, granularity);
    }

    @Operation(summary = "Top products or variants", description = "Orders created in the range, not cancelled. Revenue = item "
            + "line totals (before the order discount).")
    @GetMapping("/top-products")
    public AnalyticsResponses.TopProducts topProducts(@RequestParam(required = false) @Size(max = 10) String from,
                                                      @RequestParam(required = false) @Size(max = 10) String to,
                                                      @Parameter(description = "product (default) or variant")
                                                      @RequestParam(required = false) @Size(max = 10) String level,
                                                      @Parameter(description = "revenue (default) or quantity")
                                                      @RequestParam(required = false) @Size(max = 10) String by,
                                                      @Parameter(description = "1 to 50, default 10") @RequestParam(required = false) Integer limit) {
        return service.topProducts(from, to, level, by, limit);
    }

    @Operation(summary = "Order status funnel", description = "Orders created in the range and how far each got.")
    @GetMapping("/funnel")
    public AnalyticsResponses.Funnel funnel(@RequestParam(required = false) @Size(max = 10) String from,
                                            @RequestParam(required = false) @Size(max = 10) String to) {
        return service.funnel(from, to);
    }

    @Operation(summary = "Orders by source")
    @GetMapping("/sources")
    public AnalyticsResponses.Sources sources(@RequestParam(required = false) @Size(max = 10) String from,
                                              @RequestParam(required = false) @Size(max = 10) String to) {
        return service.sources(from, to);
    }

    @Operation(summary = "Return rates and reasons")
    @GetMapping("/returns")
    public AnalyticsResponses.Returns returns(@RequestParam(required = false) @Size(max = 10) String from,
                                              @RequestParam(required = false) @Size(max = 10) String to) {
        return service.returns(from, to);
    }

    @Operation(summary = "Courier delivery success", description = "Shipments finished (delivered or returned) in the range.")
    @GetMapping("/couriers")
    public AnalyticsResponses.Couriers couriers(@RequestParam(required = false) @Size(max = 10) String from,
                                                @RequestParam(required = false) @Size(max = 10) String to) {
        return service.couriers(from, to);
    }

    @Operation(summary = "Outstanding COD now", description = "Same numbers as /cod/summary.")
    @GetMapping("/cod-outstanding")
    public AnalyticsResponses.CodOutstanding codOutstanding() {
        return service.codOutstanding();
    }

    @Operation(summary = "Low and out-of-stock variants now")
    @GetMapping("/stock")
    public AnalyticsResponses.Stock stock() {
        return service.stock();
    }
}
