package com.sellerdesk.invoice.service;

import static com.sellerdesk.invoice.service.PdfTestSupport.SHOP;
import static com.sellerdesk.invoice.service.PdfTestSupport.fontNames;
import static com.sellerdesk.invoice.service.PdfTestSupport.longOrder;
import static com.sellerdesk.invoice.service.PdfTestSupport.open;
import static com.sellerdesk.invoice.service.PdfTestSupport.pageText;
import static com.sellerdesk.invoice.service.PdfTestSupport.sampleOrder;
import static com.sellerdesk.invoice.service.PdfTestSupport.text;
import static org.assertj.core.api.Assertions.assertThat;

import com.sellerdesk.invoice.model.DocumentType;
import com.sellerdesk.order.model.OrderStatus;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.Test;

/**
 * The PDF layouts without Spring or a database (docs/modules/INVOICE.md §10.1, §10.3): valid
 * files, exact amounts, Bangla, no money on the packing slip, long and bulk documents.
 */
class OrderPdfRendererTest {

    private static final Instant PRINTED = Instant.parse("2026-11-30T08:05:00Z");
    private final OrderPdfRenderer renderer = new OrderPdfRenderer(new InvoiceFonts());

    private byte[] invoice(OrderStatus status) {
        return renderer.render(DocumentType.INVOICE, List.of(sampleOrder(status)), SHOP, null, PRINTED);
    }

    @Test
    void anInvoiceIsAValidPdfWithTheOrderNumberAndEveryAmount() throws Exception {
        byte[] pdf = invoice(OrderStatus.CONFIRMED);

        assertThat(new String(pdf, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
        assertThat(pdf.length).isGreaterThan(1_000);
        try (PDDocument doc = open(pdf)) {
            assertThat(doc.getNumberOfPages()).isOne();
        }
        String text = text(pdf);
        assertThat(text).contains("INVOICE", "SD-1042", "Rong Fashion", "01712345678");
        // Subtotal, discount, delivery, total, advance, COD, line amounts and unit prices.
        assertThat(text).contains("৳2,800", "−৳100", "৳60", "৳2,760", "−৳500", "৳2,260", "৳2,500", "৳1,250", "৳300");
        assertThat(text).contains("Cash on delivery", "Thank you for your order.");
        // Created 2026-11-29 19:30 UTC = 30 Nov 01:30 in Dhaka; printed 14:05 Dhaka.
        assertThat(text).contains("30 Nov 2026", "Printed 30 Nov 2026 14:05").doesNotContain("29 Nov 2026");
    }

    @Test
    void banglaIsEmbeddedAndExtractsAsTheOriginalText() throws Exception {
        byte[] pdf = invoice(OrderStatus.PENDING);

        assertThat(fontNames(pdf)).anyMatch(n -> n.endsWith("+NotoSansBengali-Regular"))
                .anyMatch(n -> n.endsWith("+NotoSans-Regular"));
        // ActualText keeps the original characters even for conjuncts and pre-base vowel signs.
        assertThat(text(pdf)).contains("ঢাকা", "মিরপুর", "রহিম উদ্দিন", "কটন পাঞ্জাবি — L", "মসজিদের পাশে");
    }

    @Test
    void zeroDiscountAndAdvanceRowsAreLeftOut() throws Exception {
        byte[] pdf = renderer.render(DocumentType.INVOICE, List.of(longOrder(1)), SHOP, null, PRINTED);
        String text = text(pdf);
        assertThat(text).doesNotContain("Discount", "Advance paid");
        assertThat(text).contains("৳100", "৳120", "৳220");
    }

    @Test
    void closedOrdersAreMarked() throws Exception {
        assertThat(text(invoice(OrderStatus.CANCELLED))).contains("CANCELLED");
        assertThat(text(invoice(OrderStatus.RETURNED))).contains("RETURNED");
        assertThat(text(invoice(OrderStatus.DELIVERED))).doesNotContain("CANCELLED", "RETURNED");
    }

    @Test
    void thePackingSlipHasItemsButNoMoneyAndNoInternalData() throws Exception {
        byte[] pdf = renderer.render(DocumentType.PACKING_SLIP, List.of(sampleOrder(OrderStatus.SHIPPED)), SHOP, null,
                PRINTED);
        String text = text(pdf);
        assertThat(text).contains("PACKING SLIP", "SD-1042", "PNJ-L", "CAP-1", "Total units 3", "রহিম উদ্দিন",
                "Courier: Mock · Tracking: MCK-123");
        assertThat(text).doesNotContain("৳", "Subtotal", "Discount", "Delivery charge", "Advance", "To pay", "Cash on delivery")
                .doesNotContainPattern("Total(?! units)");
    }

    @Test
    void aLongOrderContinuesOnTheNextPageWithItsHeaderAndPageCount() throws Exception {
        byte[] pdf = renderer.render(DocumentType.INVOICE, List.of(longOrder(50)), SHOP, null, PRINTED);
        try (PDDocument doc = open(pdf)) {
            assertThat(doc.getNumberOfPages()).isGreaterThan(1);
            int pages = doc.getNumberOfPages();
            String last = pageText(pdf, pages);
            // The "of N" number is a separate template; extraction may glue it to "of".
            assertThat(last).contains("Unit price", "To pay on delivery").containsPattern("SD-77 · page " + pages + " of ?" + pages);
            assertThat(pageText(pdf, 1)).containsPattern("SD-77 · page 1 of ?" + pages);
        }
    }

    @Test
    void bulkStartsEveryOrderOnANewPageInTheRequestedOrder() throws Exception {
        byte[] pdf = renderer.render(DocumentType.PACKING_SLIP,
                List.of(sampleOrder(OrderStatus.CONFIRMED), longOrder(2)), SHOP, null, PRINTED);
        try (PDDocument doc = open(pdf)) {
            assertThat(doc.getNumberOfPages()).isEqualTo(2);
        }
        assertThat(pageText(pdf, 1)).containsPattern("SD-1042 · page 1 of ?1").doesNotContain("SD-77");
        assertThat(pageText(pdf, 2)).containsPattern("SD-77 · page 1 of ?1").doesNotContain("SD-1042");
    }

    @Test
    void anUnreadableLogoIsLeftOut() throws Exception {
        byte[] pdf = renderer.render(DocumentType.INVOICE, List.of(sampleOrder(OrderStatus.PENDING)), SHOP,
                "<html>not an image</html>".getBytes(StandardCharsets.UTF_8), PRINTED);
        assertThat(text(pdf)).contains("SD-1042", "Rong Fashion");
    }

    @Test
    void userTextIsPrintedAsPlainText() throws Exception {
        var order = sampleOrder(OrderStatus.PENDING);
        var tricky = new com.sellerdesk.order.service.OrderForDocument(order.id(), order.orderNumber(), order.status(),
                order.createdAt(), "<b>Name</b>\u0007", order.customerPhone(), order.address(), order.items(),
                order.subtotal(), order.discount(), order.deliveryCharge(), order.total(), order.advancePaid(),
                order.codAmount(), null, null);
        byte[] pdf = renderer.render(DocumentType.INVOICE, List.of(tricky), SHOP, null, PRINTED);
        assertThat(text(pdf)).contains("<b>Name</b>");
    }
}
