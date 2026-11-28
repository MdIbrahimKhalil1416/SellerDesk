package com.sellerdesk.returns.controller;

import com.sellerdesk.common.config.OpenApiConfig;
import com.sellerdesk.common.dto.PageResponse;
import com.sellerdesk.common.error.ApiError;
import com.sellerdesk.returns.dto.CloseReturnRequest;
import com.sellerdesk.returns.dto.CreateReturnRequest;
import com.sellerdesk.returns.dto.ReceiveReturnRequest;
import com.sellerdesk.returns.dto.ReturnResponse;
import com.sellerdesk.returns.dto.ReturnSummary;
import com.sellerdesk.returns.dto.UpdateReturnRequest;
import com.sellerdesk.returns.service.ReturnService;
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
import java.util.List;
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
 * Returns (docs/API.md §8a, docs/modules/RETURNS.md §6). Thin: permission, validation, service. The
 * shop always comes from the JWT inside the service.
 */
@Tag(name = "Returns", description = "Parcels and items that come back: expected → received (per-item condition) → closed")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class ReturnController {

    private static final String VIEW = "hasAuthority('RETURN_VIEW')";
    private static final String MANAGE = "hasAuthority('RETURN_MANAGE')";

    private final ReturnService returnService;

    @Operation(summary = "List returns", description = "Newest first. `status` may be repeated. `from`/`to`: Dhaka days, "
            + "both inclusive. `q`: order number (SD-1042, 1042) or customer phone.")
    @ApiResponse(responseCode = "200", description = "A page of returns")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @GetMapping("/returns")
    @PreAuthorize(VIEW)
    public PageResponse<ReturnSummary> list(
            @Parameter(description = "EXPECTED, RECEIVED, CLOSED; repeatable")
            @RequestParam(required = false) @Size(max = 3) List<@Size(max = 20) String> status,
            @Parameter(description = "CUSTOMER_REFUSED, UNREACHABLE, WRONG_ITEM, DAMAGED, OTHER")
            @RequestParam(required = false) @Size(max = 20) String reason,
            @Parameter(description = "RTO or AFTER_DELIVERY") @RequestParam(required = false) @Size(max = 20) String kind,
            @Parameter(description = "COURIER or MANUAL") @RequestParam(required = false) @Size(max = 20) String source,
            @Parameter(description = "YYYY-MM-DD, Dhaka day, inclusive") @RequestParam(required = false) @Size(max = 10) String from,
            @Parameter(description = "YYYY-MM-DD, Dhaka day, inclusive") @RequestParam(required = false) @Size(max = 10) String to,
            @Parameter(description = "Order number or customer phone") @RequestParam(required = false) @Size(max = 30) String q,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return returnService.list(status, reason, kind, source, from, to, q, page, size);
    }

    @Operation(summary = "Get a return")
    @ApiResponse(responseCode = "200", description = "The return")
    @ApiResponse(responseCode = "404", description = "NOT_FOUND (unknown, or of another shop)", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @GetMapping("/returns/{id}")
    @PreAuthorize(VIEW)
    public ReturnResponse get(@PathVariable String id) {
        return returnService.get(id);
    }

    @Operation(summary = "Returns of an order", description = "Newest first.")
    @ApiResponse(responseCode = "200", description = "The order's returns")
    @ApiResponse(responseCode = "404", description = "NOT_FOUND: order unknown or of another shop", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @GetMapping("/orders/{id}/returns")
    @PreAuthorize("hasAuthority('RETURN_VIEW') and hasAuthority('ORDER_VIEW')")
    public List<ReturnSummary> forOrder(@PathVariable String id) {
        return returnService.forOrder(id);
    }

    @Operation(summary = "Create a return", description = "For a DELIVERED order (customer sends items back) or a SHIPPED "
            + "order without an active courier shipment. Status EXPECTED; nothing is restocked until it is received. A "
            + "SHIPPED order becomes RETURNED. The same requestId again returns the first return with 200.")
    @ApiResponse(responseCode = "201", description = "Created")
    @ApiResponse(responseCode = "200", description = "Repeated requestId: the return created the first time")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED / MALFORMED_REQUEST", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "404", description = "NOT_FOUND: order unknown or of another shop, or variant not in the order",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "409", description = "ORDER_NOT_RETURNABLE, RETURN_QUANTITY_EXCEEDED, SHIPMENT_ACTIVE, REQUEST_ID_REUSED",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    @PostMapping("/orders/{id}/returns")
    @PreAuthorize(MANAGE)
    public ResponseEntity<ReturnResponse> create(@PathVariable String id, @Valid @RequestBody CreateReturnRequest request) {
        ReturnService.CreateResult result = returnService.create(id, request);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.response());
    }

    @Operation(summary = "Receive (EXPECTED → RECEIVED)", description = "Condition of every item: restockable units go back "
            + "on the shelf (stock RETURN), damaged units are only recorded, the rest is missing. Receiving again changes nothing.")
    @ApiResponse(responseCode = "200", description = "Received (or already received)")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED (an item missing or listed twice, more than expected)",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "409", description = "INVALID_RETURN_STATUS (CLOSED) or STOCK_LIMIT_EXCEEDED",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    @PostMapping("/returns/{id}/receive")
    @PreAuthorize(MANAGE)
    public ReturnResponse receive(@PathVariable String id, @Valid @RequestBody ReceiveReturnRequest request) {
        return returnService.receive(id, request);
    }

    @Operation(summary = "Close", description = "From RECEIVED, or from EXPECTED with notes (parcel never arrived). The return "
            + "shipping loss must be known.")
    @ApiResponse(responseCode = "200", description = "Closed (or already closed)")
    @ApiResponse(responseCode = "409", description = "RETURN_LOSS_REQUIRED", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @PostMapping("/returns/{id}/close")
    @PreAuthorize(MANAGE)
    public ReturnResponse close(@PathVariable String id, @Valid @RequestBody(required = false) CloseReturnRequest request) {
        return returnService.close(id, request);
    }

    @Operation(summary = "Edit reason, notes or loss", description = "Until CLOSED. Only the fields sent change.")
    @ApiResponse(responseCode = "200", description = "Updated")
    @ApiResponse(responseCode = "409", description = "INVALID_RETURN_STATUS or CONCURRENT_MODIFICATION",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    @PatchMapping("/returns/{id}")
    @PreAuthorize(MANAGE)
    public ReturnResponse update(@PathVariable String id, @Valid @RequestBody UpdateReturnRequest request) {
        return returnService.update(id, request);
    }
}
