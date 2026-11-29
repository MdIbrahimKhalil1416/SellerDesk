package com.sellerdesk.cod.controller;

import com.sellerdesk.cod.dto.CodRequests;
import com.sellerdesk.cod.dto.CodResponses;
import com.sellerdesk.cod.service.SettlementService;
import com.sellerdesk.common.config.OpenApiConfig;
import com.sellerdesk.common.dto.PageResponse;
import com.sellerdesk.common.error.ApiError;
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
 * COD reconciliation (docs/API.md §8b, docs/modules/COD.md §5). Thin: permission, validation,
 * service. The shop always comes from the JWT inside the service. Money in poisha.
 */
@Tag(name = "COD", description = "Courier payouts: unsettled shipments, settlements, payments, disputes, outstanding COD")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
@RestController
@RequestMapping("/api/v1/cod")
@RequiredArgsConstructor
public class CodController {

    private static final String VIEW = "hasAuthority('COD_VIEW')";
    private static final String MANAGE = "hasAuthority('COD_MANAGE')";

    private final SettlementService service;

    // ==== Shipments ======================================================================

    @Operation(summary = "Unsettled shipments", description = "Delivered and returned courier shipments with all fees known "
            + "and in no settlement, oldest first. `from`/`to`: Dhaka days on finishedAt, inclusive.")
    @ApiResponse(responseCode = "200", description = "A page of shipments")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @GetMapping("/shipments/unsettled")
    @PreAuthorize(VIEW)
    public PageResponse<CodResponses.CodShipment> unsettled(
            @Parameter(description = "MOCK") @RequestParam(required = false) @Size(max = 20) String provider,
            @Parameter(description = "DELIVERED or RETURNED") @RequestParam(required = false) @Size(max = 20) String outcome,
            @RequestParam(required = false) @Size(max = 10) String from,
            @RequestParam(required = false) @Size(max = 10) String to,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "50") @Min(1) @Max(500) int size) {
        return service.unsettled(provider, outcome, from, to, page, size);
    }

    @Operation(summary = "Shipments with missing fees", description = "Finished, but the courier did not report every fee: "
            + "enter them by hand before they can be settled.")
    @ApiResponse(responseCode = "200", description = "A page of shipments")
    @GetMapping("/shipments/missing-fees")
    @PreAuthorize(VIEW)
    public PageResponse<CodResponses.CodShipment> missingFees(
            @RequestParam(required = false) @Size(max = 20) String provider,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "50") @Min(1) @Max(500) int size) {
        return service.missingFees(provider, page, size);
    }

    @Operation(summary = "Enter fees by hand", description = "Only for a delivered or returned shipment in no settlement. "
            + "Recomputes the expected payout.")
    @ApiResponse(responseCode = "200", description = "The shipment")
    @ApiResponse(responseCode = "404", description = "NOT_FOUND", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "409", description = "SHIPMENT_LOCKED or SHIPMENT_NOT_SETTLEABLE",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    @PatchMapping("/shipments/{id}/fees")
    @PreAuthorize(MANAGE)
    public CodResponses.CodShipment setFees(@PathVariable String id, @Valid @RequestBody CodRequests.Fees request) {
        return service.setFees(id, request);
    }

    // ==== Settlements ====================================================================

    @Operation(summary = "Create a settlement", description = "One courier payout from OPEN shipments of one courier. "
            + "A shipment can be in only one settlement. The same requestId again returns the first settlement with 200.")
    @ApiResponse(responseCode = "201", description = "Created (PENDING)")
    @ApiResponse(responseCode = "200", description = "Repeated requestId")
    @ApiResponse(responseCode = "404", description = "NOT_FOUND: a shipment unknown or of another shop",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "409", description = "SHIPMENT_NOT_SETTLEABLE, SHIPMENT_ALREADY_SETTLED, SETTLEMENT_NOT_POSITIVE, "
            + "REQUEST_ID_REUSED", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @PostMapping("/settlements")
    @PreAuthorize(MANAGE)
    public ResponseEntity<CodResponses.Settlement> create(@Valid @RequestBody CodRequests.CreateSettlement request) {
        SettlementService.CreateResult result = service.create(request);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.settlement());
    }

    @Operation(summary = "List settlements", description = "Newest first. `from`/`to`: Dhaka days on createdAt, inclusive.")
    @ApiResponse(responseCode = "200", description = "A page of settlements")
    @GetMapping("/settlements")
    @PreAuthorize(VIEW)
    public PageResponse<CodResponses.SettlementSummary> list(
            @Parameter(description = "PENDING, PARTIAL, SETTLED, DISPUTED, VOID") @RequestParam(required = false) @Size(max = 20) String status,
            @RequestParam(required = false) @Size(max = 20) String provider,
            @RequestParam(required = false) @Size(max = 10) String from,
            @RequestParam(required = false) @Size(max = 10) String to,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return service.list(status, provider, from, to, page, size);
    }

    @Operation(summary = "Get a settlement")
    @ApiResponse(responseCode = "200", description = "The settlement")
    @ApiResponse(responseCode = "404", description = "NOT_FOUND (unknown, or of another shop)", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @GetMapping("/settlements/{id}")
    @PreAuthorize(VIEW)
    public CodResponses.Settlement get(@PathVariable String id) {
        return service.get(id);
    }

    @Operation(summary = "Record a payment", description = "Money the courier paid. Received amount, difference and status are "
            + "recomputed by the server. The same requestId again records nothing.")
    @ApiResponse(responseCode = "200", description = "The settlement")
    @ApiResponse(responseCode = "409", description = "SETTLEMENT_CLOSED, REQUEST_ID_REUSED, CONCURRENT_MODIFICATION",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    @PostMapping("/settlements/{id}/payments")
    @PreAuthorize(MANAGE)
    public CodResponses.Settlement recordPayment(@PathVariable String id, @Valid @RequestBody CodRequests.RecordPayment request) {
        return service.recordPayment(id, request);
    }

    @Operation(summary = "Mark disputed")
    @ApiResponse(responseCode = "200", description = "DISPUTED")
    @ApiResponse(responseCode = "409", description = "INVALID_SETTLEMENT_STATUS", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @PostMapping("/settlements/{id}/dispute")
    @PreAuthorize(MANAGE)
    public CodResponses.Settlement dispute(@PathVariable String id, @Valid @RequestBody CodRequests.Reason request) {
        return service.dispute(id, request.reason());
    }

    @Operation(summary = "Resolve a dispute", description = "The status goes back to what the amounts say.")
    @ApiResponse(responseCode = "200", description = "The settlement")
    @ApiResponse(responseCode = "409", description = "INVALID_SETTLEMENT_STATUS", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @PostMapping("/settlements/{id}/resolve")
    @PreAuthorize(MANAGE)
    public CodResponses.Settlement resolve(@PathVariable String id, @Valid @RequestBody(required = false) CodRequests.Resolve request) {
        return service.resolve(id, request == null ? null : request.note());
    }

    @Operation(summary = "Void", description = "Only a PENDING settlement without payments; its shipments become unsettled again.")
    @ApiResponse(responseCode = "200", description = "VOID")
    @ApiResponse(responseCode = "409", description = "INVALID_SETTLEMENT_STATUS", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @PostMapping("/settlements/{id}/void")
    @PreAuthorize(MANAGE)
    public CodResponses.Settlement voidSettlement(@PathVariable String id, @Valid @RequestBody CodRequests.Reason request) {
        return service.voidSettlement(id, request.reason());
    }

    @Operation(summary = "Outstanding COD per courier", description = "Unsettled shipments plus what open settlements still lack.")
    @ApiResponse(responseCode = "200", description = "One row per courier")
    @GetMapping("/summary")
    @PreAuthorize(VIEW)
    public List<CodResponses.Outstanding> summary() {
        return service.summary();
    }
}
