package com.sellerdesk.profit.controller;

import com.sellerdesk.common.config.OpenApiConfig;
import com.sellerdesk.common.error.ApiError;
import com.sellerdesk.profit.dto.ProfitResponses;
import com.sellerdesk.profit.service.ProfitService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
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

/**
 * Profit (docs/API.md §9c, docs/modules/PROFIT.md §7.2). Read-only, {@code PROFIT_VIEW}.
 * {@code from} / {@code to}: Dhaka days {@code YYYY-MM-DD}, both inclusive, both or neither (neither =
 * the last 30 days), at most 366 days. Money in poisha, margins in basis points.
 */
@Tag(name = "Profit", description = "Net profit, product margins, expenses by category, orders left out")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
@RestController
@RequestMapping("/api/v1/profit")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('PROFIT_VIEW')")
public class ProfitController {

    private final ProfitService service;

    @Operation(summary = "Profit for a range", description = "Delivered orders (by delivery date) whose cost and courier "
            + "fees are known, minus courier charges, COD fees, return losses (by receive date) and expenses (by "
            + "expense date). Orders and returns left out are counted with the reason.")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED (dates, range)", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "503", description = "PROFIT_TIMEOUT: try a shorter range", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @GetMapping("/summary")
    public ProfitResponses.Summary summary(@RequestParam(required = false) @Size(max = 10) String from,
                                           @RequestParam(required = false) @Size(max = 10) String to) {
        return service.summary(from, to);
    }

    @Operation(summary = "Margin per product or variant", description = "Delivered orders whose cost is known. Revenue = "
            + "item line totals (before the order discount). `uncosted` lists units sold in orders with an unknown cost.")
    @GetMapping("/products")
    public ProfitResponses.Products products(@RequestParam(required = false) @Size(max = 10) String from,
                                             @RequestParam(required = false) @Size(max = 10) String to,
                                             @Parameter(description = "product (default) or variant")
                                             @RequestParam(required = false) @Size(max = 10) String level,
                                             @Parameter(description = "grossProfit (default), revenue or margin")
                                             @RequestParam(required = false) @Size(max = 15) String sort,
                                             @Parameter(description = "1 to 50, default 20") @RequestParam(required = false) Integer limit) {
        return service.products(from, to, level, sort, limit);
    }

    @Operation(summary = "Expenses per category", description = "All six categories, zeros included. Archived expenses are not counted.")
    @GetMapping("/expenses-by-category")
    public ProfitResponses.ExpensesByCategory expensesByCategory(@RequestParam(required = false) @Size(max = 10) String from,
                                                                 @RequestParam(required = false) @Size(max = 10) String to) {
        return service.expensesByCategory(from, to);
    }

    @Operation(summary = "Delivered orders left out of profit", description = "Newest delivery first, with the reasons: "
            + "COST_UNKNOWN (an item has no cost) or FEES_UNKNOWN (no courier fees).")
    @GetMapping("/excluded-orders")
    public ProfitResponses.ExcludedOrderPage excludedOrders(@RequestParam(required = false) @Size(max = 10) String from,
                                                            @RequestParam(required = false) @Size(max = 10) String to,
                                                            @Parameter(description = "COST_UNKNOWN or FEES_UNKNOWN; both when omitted")
                                                            @RequestParam(required = false) @Size(max = 20) String reason,
                                                            @RequestParam(defaultValue = "0") @Min(0) int page,
                                                            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return service.excludedOrders(from, to, reason, page, size);
    }
}
