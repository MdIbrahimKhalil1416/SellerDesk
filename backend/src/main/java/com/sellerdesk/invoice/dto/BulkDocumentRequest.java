package com.sellerdesk.invoice.dto;

import com.sellerdesk.invoice.model.DocumentType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * {@code POST /orders/documents}: one PDF with a document per order, in this order
 * (docs/modules/INVOICE.md §6). Duplicates are refused by the service ({@code 400}).
 *
 * @param orderIds 1–50 order ids of the current shop
 */
public record BulkDocumentRequest(
        @NotNull DocumentType type,
        @NotNull @Size(min = 1, max = BulkDocumentRequest.MAX_ORDERS) List<@NotBlank @Size(max = 64) String> orderIds) {

    /** Same as {@code POST /orders/bulk-status}. */
    public static final int MAX_ORDERS = 50;
}
