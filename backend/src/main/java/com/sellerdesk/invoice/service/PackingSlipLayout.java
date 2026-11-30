package com.sellerdesk.invoice.service;

import com.sellerdesk.invoice.service.InvoiceFonts.Style;
import com.sellerdesk.order.service.OrderForDocument;
import com.sellerdesk.shop.service.ShopService;
import java.util.ArrayList;
import java.util.List;
import org.openpdf.text.Document;
import org.openpdf.text.DocumentException;
import org.openpdf.text.Element;
import org.openpdf.text.Image;
import org.openpdf.text.Rectangle;
import org.openpdf.text.pdf.PdfContentByte;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPCellEvent;
import org.openpdf.text.pdf.PdfPTable;

/**
 * The packing slip of one order (docs/modules/INVOICE.md §2.2): who gets it and what goes in.
 * <b>No money at all</b>: no prices, totals, discount, advance or COD amount, and no internal note
 * (the slip goes into the parcel).
 */
final class PackingSlipLayout {

    private PackingSlipLayout() {
    }

    static void write(Document doc, InvoiceFonts fonts, ShopService.DocumentHeader shop, Image logo,
                      OrderForDocument o) throws DocumentException {
        PdfBlocks.header(doc, fonts, shop, logo, "PACKING SLIP", o, false);

        PdfPTable to = new PdfPTable(1);
        to.setWidthPercentage(100);
        PdfPCell cell = PdfBlocks.plain();
        cell.addElement(fonts.phrase("Deliver to", Style.bold(9).withColor(PdfBlocks.MUTED)));
        cell.addElement(fonts.phrase(o.customerName() + " · " + o.customerPhone(), Style.bold(11)));
        cell.addElement(fonts.phrase(PdfBlocks.address(o.address(), true), Style.of(10)));
        List<String> shipping = new ArrayList<>();
        if (o.courierName() != null && !o.courierName().isBlank()) {
            shipping.add("Courier: " + o.courierName());
        }
        if (o.trackingId() != null && !o.trackingId().isBlank()) {
            shipping.add("Tracking: " + o.trackingId());
        }
        if (!shipping.isEmpty()) {
            cell.addElement(fonts.phrase(String.join(" · ", shipping), Style.of(10).withColor(PdfBlocks.MUTED)));
        }
        to.addCell(cell);
        to.setSpacingAfter(12);
        doc.add(to);

        PdfPTable items = new PdfPTable(new float[] {6, 58, 22, 14});
        items.setWidthPercentage(100);
        items.setHeaderRows(1);
        items.addCell(PdfBlocks.headCell(fonts, "", Element.ALIGN_LEFT));
        items.addCell(PdfBlocks.headCell(fonts, "Item", Element.ALIGN_LEFT));
        items.addCell(PdfBlocks.headCell(fonts, "SKU", Element.ALIGN_LEFT));
        items.addCell(PdfBlocks.headCell(fonts, "Qty", Element.ALIGN_RIGHT));
        int units = 0;
        for (OrderForDocument.Item item : o.items()) {
            PdfPCell box = PdfBlocks.cell(fonts.phrase(" ", Style.of(10)), Element.ALIGN_LEFT);
            box.setCellEvent(TICK_BOX);
            items.addCell(box);
            items.addCell(PdfBlocks.cell(fonts.phrase(PdfBlocks.itemName(item), Style.of(11)), Element.ALIGN_LEFT));
            items.addCell(PdfBlocks.cell(fonts.phrase(item.sku(), Style.of(10).withColor(PdfBlocks.MUTED)), Element.ALIGN_LEFT));
            items.addCell(PdfBlocks.cell(fonts.phrase(Integer.toString(item.quantity()), Style.bold(12)), Element.ALIGN_RIGHT));
            units += item.quantity();
        }
        PdfPCell label = PdfBlocks.cell(fonts.phrase("Total units", Style.bold(10)), Element.ALIGN_RIGHT);
        label.setColspan(3);
        label.setBorder(Rectangle.NO_BORDER);
        items.addCell(label);
        PdfPCell total = PdfBlocks.cell(fonts.phrase(Integer.toString(units), Style.bold(12)), Element.ALIGN_RIGHT);
        total.setBorder(Rectangle.NO_BORDER);
        items.addCell(total);
        doc.add(items);
    }

    /** An empty square to tick by hand, drawn in the cell (no font needs a ☐ glyph). */
    private static final PdfPCellEvent TICK_BOX = (cell, position, canvases) -> {
        PdfContentByte cb = canvases[PdfPTable.LINECANVAS];
        float size = 9;
        float x = position.getLeft() + 4;
        float y = position.getBottom() + (position.getHeight() - size) / 2;
        cb.saveState();
        cb.setColorStroke(PdfBlocks.MUTED);
        cb.setLineWidth(0.8f);
        cb.rectangle(x, y, size, size);
        cb.stroke();
        cb.restoreState();
    };
}
