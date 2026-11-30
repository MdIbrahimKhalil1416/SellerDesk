package com.sellerdesk.invoice.controller;

import com.sellerdesk.common.config.OpenApiConfig;
import com.sellerdesk.common.error.ApiError;
import com.sellerdesk.invoice.dto.BulkDocumentRequest;
import com.sellerdesk.invoice.model.DocumentType;
import com.sellerdesk.invoice.service.InvoiceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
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
 * Invoice and packing slip PDFs (docs/API.md §7a, docs/modules/INVOICE.md §6). {@code ORDER_VIEW}.
 *
 * <p>Returns the PDF bytes, not a DTO: a file download is the one kind of response that is not
 * JSON. Errors are still the usual JSON {@code ApiError}.
 */
@Tag(name = "Order documents", description = "Invoice and packing slip PDFs, one order or many")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
@RestController
@RequestMapping("/api/v1/orders")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('ORDER_VIEW')")
public class InvoiceController {

    private static final MediaType PDF = MediaType.APPLICATION_PDF;

    private final InvoiceService service;

    @Operation(summary = "Invoice PDF of one order", description = "With prices and totals. Opens in the browser; "
            + "?download=true saves it instead.")
    @ApiResponse(responseCode = "200", content = @Content(mediaType = "application/pdf"))
    @ApiResponse(responseCode = "404", description = "NOT_FOUND (also another shop's order)",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class)))
    @GetMapping("/{id}/invoice")
    public ResponseEntity<byte[]> invoice(@PathVariable String id,
                                          @Parameter(description = "true: save as a file instead of opening it")
                                          @RequestParam(defaultValue = "false") boolean download) {
        return pdf(service.single(id, DocumentType.INVOICE), download);
    }

    @Operation(summary = "Packing slip PDF of one order", description = "Items and quantities, no prices.")
    @ApiResponse(responseCode = "200", content = @Content(mediaType = "application/pdf"))
    @GetMapping("/{id}/packing-slip")
    public ResponseEntity<byte[]> packingSlip(@PathVariable String id,
                                              @RequestParam(defaultValue = "false") boolean download) {
        return pdf(service.single(id, DocumentType.PACKING_SLIP), download);
    }

    @Operation(summary = "One PDF for many orders", description = "1–50 unique order ids, printed in this order, each "
            + "on a new page. Any unknown id → 404 naming it, and no PDF. Changes nothing.")
    @ApiResponse(responseCode = "200", content = @Content(mediaType = "application/pdf"))
    @ApiResponse(responseCode = "503", description = "PDF_BUSY: try again in a moment",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class)))
    @PostMapping("/documents")
    public ResponseEntity<byte[]> bulk(@Valid @RequestBody BulkDocumentRequest request) {
        return pdf(service.bulk(request), true);
    }

    private static ResponseEntity<byte[]> pdf(InvoiceService.PdfFile file, boolean download) {
        ContentDisposition disposition = (download ? ContentDisposition.attachment() : ContentDisposition.inline())
                .filename(file.fileName())
                .build();
        return ResponseEntity.ok()
                .contentType(PDF)
                .contentLength(file.content().length)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                // Holds a customer's phone and address: no browser or proxy may keep a copy.
                .cacheControl(CacheControl.noStore())
                .body(file.content());
    }
}
