package com.sellerdesk.expense.controller;

import com.sellerdesk.common.config.OpenApiConfig;
import com.sellerdesk.common.error.ApiError;
import com.sellerdesk.expense.dto.CreateExpenseRequest;
import com.sellerdesk.expense.dto.ExpensePage;
import com.sellerdesk.expense.dto.ExpenseResponse;
import com.sellerdesk.expense.dto.UpdateExpenseRequest;
import com.sellerdesk.expense.service.ExpenseService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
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
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The expense book (docs/API.md §9c, docs/modules/PROFIT.md §7.1). Thin: permission, validation,
 * service. The shop always comes from the JWT inside the service.
 */
@Tag(name = "Expenses", description = "Shop expenses (ads, packaging, salary, rent, utilities, other) for profit")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
@RestController
@RequestMapping("/api/v1/expenses")
@RequiredArgsConstructor
public class ExpenseController {

    private static final String VIEW = "hasAuthority('PROFIT_VIEW') or hasAuthority('EXPENSE_MANAGE')";
    private static final String MANAGE = "hasAuthority('EXPENSE_MANAGE')";

    private final ExpenseService service;

    @Operation(summary = "List expenses", description = "Newest expense date first. `from`/`to`: Dhaka days, both "
            + "inclusive. `totalAmount` is the sum of every expense matching the filter.")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @GetMapping
    @PreAuthorize(VIEW)
    public ExpensePage list(
            @Parameter(description = "YYYY-MM-DD, Dhaka day, inclusive") @RequestParam(required = false) @Size(max = 10) String from,
            @Parameter(description = "YYYY-MM-DD, Dhaka day, inclusive") @RequestParam(required = false) @Size(max = 10) String to,
            @Parameter(description = "ADS, PACKAGING, SALARY, RENT, UTILITIES, OTHER")
            @RequestParam(required = false) @Size(max = 20) String category,
            @Parameter(description = "false (default), true or all") @RequestParam(required = false) @Size(max = 5) String archived,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return service.list(from, to, category, archived, page, size);
    }

    @Operation(summary = "Get an expense")
    @ApiResponse(responseCode = "404", description = "NOT_FOUND (unknown, or of another shop)", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @GetMapping("/{id}")
    @PreAuthorize(VIEW)
    public ExpenseResponse get(@PathVariable String id) {
        return service.get(id);
    }

    @Operation(summary = "Record an expense", description = "The same requestId again returns the first expense with 200.")
    @ApiResponse(responseCode = "201", description = "Created")
    @ApiResponse(responseCode = "200", description = "Repeated requestId: the expense created the first time")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED / MALFORMED_REQUEST", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "409", description = "REQUEST_ID_REUSED", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @PostMapping
    @PreAuthorize(MANAGE)
    public ResponseEntity<ExpenseResponse> create(@Valid @RequestBody CreateExpenseRequest request) {
        ExpenseService.CreateResult result = service.create(request);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.response());
    }

    @Operation(summary = "Edit an expense", description = "Only the fields sent change. Not when archived.")
    @ApiResponse(responseCode = "404", description = "NOT_FOUND", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "409", description = "EXPENSE_ARCHIVED or CONCURRENT_MODIFICATION", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @PatchMapping("/{id}")
    @PreAuthorize(MANAGE)
    public ExpenseResponse update(@PathVariable String id, @Valid @RequestBody UpdateExpenseRequest request) {
        return service.update(id, request);
    }

    @Operation(summary = "Archive an expense", description = "Takes it out of every total. Archiving again changes nothing.")
    @ApiResponse(responseCode = "404", description = "NOT_FOUND", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @PostMapping("/{id}/archive")
    @PreAuthorize(MANAGE)
    public ExpenseResponse archive(@PathVariable String id) {
        return service.archive(id);
    }
}
