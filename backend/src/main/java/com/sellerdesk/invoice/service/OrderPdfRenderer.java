package com.sellerdesk.invoice.service;

import com.sellerdesk.invoice.model.DocumentType;
import com.sellerdesk.invoice.service.InvoiceFonts.Style;
import com.sellerdesk.order.service.OrderForDocument;
import com.sellerdesk.shop.service.ShopService;
import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.openpdf.text.Document;
import org.openpdf.text.DocumentException;
import org.openpdf.text.Element;
import org.openpdf.text.Image;
import org.openpdf.text.PageSize;
import org.openpdf.text.pdf.ColumnText;
import org.openpdf.text.pdf.PdfContentByte;
import org.openpdf.text.pdf.PdfPageEventHelper;
import org.openpdf.text.pdf.PdfTemplate;
import org.openpdf.text.pdf.PdfWriter;
import org.springframework.stereotype.Component;

/**
 * Builds the PDF of one or more orders <b>in memory</b> (docs/modules/INVOICE.md §2.3, §6): if
 * anything fails, the caller still sends a JSON error instead of half a file. A4 portrait, 15 mm
 * margins; each order starts on a new page; the footer says "SD-1042 · page 1 of 2", counted per
 * order.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderPdfRenderer {

    /** 15 mm in PDF points (1 pt = 1/72 inch). */
    static final float MARGIN = 42.5f;
    /** Room for the page footer. */
    static final float BOTTOM = 56f;

    private final InvoiceFonts fonts;

    /**
     * @param logoPng the shop logo as image bytes, or {@code null}. An unreadable logo is left out.
     */
    public byte[] render(DocumentType type, List<OrderForDocument> orders, ShopService.DocumentHeader shop,
                         byte[] logoPng, Instant printedAt) {
        Image logo = readLogo(logoPng);
        ByteArrayOutputStream out = new ByteArrayOutputStream(32 * 1024);
        Document doc = new Document(PageSize.A4, MARGIN, MARGIN, MARGIN, BOTTOM);
        try {
            PdfWriter writer = PdfWriter.getInstance(doc, out);
            writer.setFullCompression();
            OrderFooter footer = new OrderFooter(fonts);
            writer.setPageEvent(footer);
            doc.addTitle(orders.size() == 1 ? type.title() + " " + orders.get(0).orderNumber() : type.title());
            doc.addCreator("SellerDesk");
            doc.open();
            for (int i = 0; i < orders.size(); i++) {
                OrderForDocument order = orders.get(i);
                if (i > 0) {
                    // Ends the previous order's last page (its footer is written now), then the
                    // previous order's page count is known.
                    doc.newPage();
                    footer.finishOrder();
                }
                footer.startOrder(order.orderNumber());
                switch (type) {
                    case INVOICE -> InvoiceLayout.write(doc, fonts, shop, logo, order, printedAt);
                    case PACKING_SLIP -> PackingSlipLayout.write(doc, fonts, shop, logo, order);
                }
            }
            doc.close();
        } catch (DocumentException e) {
            throw new IllegalStateException("PDF could not be generated", e);
        }
        return out.toByteArray();
    }

    /** Any problem with the image → no logo (docs/modules/INVOICE.md §7). */
    private static Image readLogo(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            return null;
        }
        try {
            return Image.getInstance(bytes);
        } catch (Exception e) {
            log.warn("Shop logo could not be read, printing without it: {}", e.getClass().getSimpleName());
            return null;
        }
    }

    /**
     * Writes "SD-1042 · page n of N" at the bottom of every page. N is not known while the order
     * is being written, so it is a small template, filled in when the order is finished.
     */
    static final class OrderFooter extends PdfPageEventHelper {

        private final InvoiceFonts fonts;
        private String orderNumber;
        private int pages;
        private PdfTemplate total;

        OrderFooter(InvoiceFonts fonts) {
            this.fonts = fonts;
        }

        void startOrder(String number) {
            this.orderNumber = number;
            this.pages = 0;
            this.total = null;
        }

        @Override
        public void onEndPage(PdfWriter writer, Document document) {
            if (orderNumber == null) {
                return;
            }
            PdfContentByte cb = writer.getDirectContent();
            if (total == null) {
                total = cb.createTemplate(24, 12);
            }
            pages++;
            float right = document.right();
            float y = document.bottom() - 24;
            ColumnText.showTextAligned(cb, Element.ALIGN_RIGHT,
                    fonts.phrase(orderNumber + " · page " + pages + " of", Style.of(8).withColor(PdfBlocks.MUTED)),
                    right - 27, y, 0); // a trailing space would be trimmed: leave a 3 pt gap instead
            cb.addTemplate(total, right - 24, y - 3);
        }

        /** Fills "of N" on every page of the order that just ended. */
        void finishOrder() {
            if (total != null) {
                ColumnText.showTextAligned(total, Element.ALIGN_LEFT,
                        fonts.phrase(Integer.toString(pages), Style.of(8).withColor(PdfBlocks.MUTED)), 0, 3, 0);
            }
        }

        @Override
        public void onCloseDocument(PdfWriter writer, Document document) {
            finishOrder();
        }
    }
}
