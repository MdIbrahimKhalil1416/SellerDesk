package com.sellerdesk.invoice.service;

import com.sellerdesk.common.error.ApiError;
import com.sellerdesk.common.error.FieldValidationException;
import com.sellerdesk.invoice.dto.BulkDocumentRequest;
import com.sellerdesk.invoice.model.DocumentType;
import com.sellerdesk.order.service.OrderForDocument;
import com.sellerdesk.order.service.OrderService;
import com.sellerdesk.shop.service.ShopService;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Invoices and packing slips (docs/modules/INVOICE.md). Read-only: nothing is stored.
 *
 * <p>The shop is always the logged-in user's: orders are read through
 * {@link OrderService#forDocuments}, which only ever finds the current shop's orders, so another
 * shop's order id is "not found", exactly like an unknown id.
 */
@Service
@RequiredArgsConstructor
public class InvoiceService {

    private static final DateTimeFormatter BULK_STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm")
            .withZone(PdfBlocks.DHAKA);

    private final OrderService orderService;
    private final ShopService shopService;
    private final OrderPdfRenderer renderer;
    private final LogoFetcher logoFetcher;
    private final PdfGenerationGuard guard;
    private final Clock clock;

    /** A generated PDF and the file name to offer. */
    public record PdfFile(byte[] content, String fileName) {
    }

    /** The document of one order. Unknown or another shop's order → 404. */
    public PdfFile single(String orderId, DocumentType type) {
        OrderForDocument order = orderService.forDocuments(List.of(orderId == null ? "" : orderId)).get(orderId);
        if (order == null) {
            throw new DocumentOrdersNotFoundException(List.of());
        }
        byte[] pdf = render(type, List.of(order));
        return new PdfFile(pdf, safe(type.fileStem() + "-" + order.orderNumber()) + ".pdf");
    }

    /**
     * One PDF with the document of every order, in the order of the request. Any unknown or other
     * shop's id → 404 naming it, and no PDF at all.
     */
    public PdfFile bulk(BulkDocumentRequest request) {
        List<String> ids = request.orderIds();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < ids.size(); i++) {
            if (!seen.add(ids.get(i))) {
                throw new FieldValidationException("orderIds[" + i + "]", "is listed twice");
            }
        }
        Map<String, OrderForDocument> found = orderService.forDocuments(ids);
        List<OrderForDocument> orders = new ArrayList<>();
        List<ApiError.FieldError> missing = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            OrderForDocument order = found.get(ids.get(i));
            if (order == null) {
                missing.add(new ApiError.FieldError("orderIds[" + i + "]", "Order not found"));
            } else {
                orders.add(order);
            }
        }
        if (!missing.isEmpty()) {
            throw new DocumentOrdersNotFoundException(missing);
        }
        byte[] pdf = render(request.type(), orders);
        return new PdfFile(pdf, request.type().bulkFileStem() + "-" + BULK_STAMP.format(Instant.now(clock)) + ".pdf");
    }

    private byte[] render(DocumentType type, List<OrderForDocument> orders) {
        ShopService.DocumentHeader shop = shopService.documentHeader();
        // Fetched once per request (and cached), outside the guard: waiting for the network must
        // not hold one of the few generation slots.
        byte[] logo = logoFetcher.fetch(shop.logoUrl()).orElse(null);
        Instant now = Instant.now(clock);
        return guard.run(() -> renderer.render(type, orders, shop, logo, now));
    }

    /** Only A–Z, a–z, 0–9 and '-' in file names (the order prefix is already limited to these). */
    private static String safe(String name) {
        return name.replaceAll("[^A-Za-z0-9-]", "-");
    }
}
