package com.sellerdesk.invoice.service;

import com.sellerdesk.invoice.service.InvoiceFonts.Style;
import com.sellerdesk.order.service.OrderForDocument;
import com.sellerdesk.shop.service.ShopService;
import java.time.Instant;
import org.openpdf.text.Document;
import org.openpdf.text.DocumentException;
import org.openpdf.text.Element;
import org.openpdf.text.Image;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;

/**
 * The customer invoice of one order (docs/modules/INVOICE.md §2.1). Every amount is printed from
 * the order exactly as stored; nothing is recomputed.
 */
final class InvoiceLayout {

    private InvoiceLayout() {
    }

    static void write(Document doc, InvoiceFonts fonts, ShopService.DocumentHeader shop, Image logo,
                      OrderForDocument o, Instant printedAt) throws DocumentException {
        PdfBlocks.header(doc, fonts, shop, logo, "INVOICE", o, true);

        // Customer and payment
        PdfPTable parties = new PdfPTable(new float[] {62, 38});
        parties.setWidthPercentage(100);
        PdfPCell customer = PdfBlocks.plain();
        customer.addElement(fonts.phrase("Bill to / deliver to", Style.bold(9).withColor(PdfBlocks.MUTED)));
        customer.addElement(fonts.phrase(o.customerName(), Style.bold(11)));
        customer.addElement(fonts.phrase(o.customerPhone(), Style.of(10)));
        customer.addElement(fonts.phrase(PdfBlocks.address(o.address(), true), Style.of(10)));
        parties.addCell(customer);
        PdfPCell payment = PdfBlocks.plain();
        payment.addElement(fonts.phrase("Payment", Style.bold(9).withColor(PdfBlocks.MUTED)));
        payment.addElement(fonts.phrase(o.codAmount() > 0 ? "Cash on delivery" : "Paid in advance", Style.of(10)));
        parties.addCell(payment);
        parties.setSpacingAfter(12);
        doc.add(parties);

        // Items: the header row repeats on every page of a long order.
        PdfPTable items = new PdfPTable(new float[] {5, 43, 16, 8, 14, 14});
        items.setWidthPercentage(100);
        items.setHeaderRows(1);
        items.addCell(PdfBlocks.headCell(fonts, "#", Element.ALIGN_LEFT));
        items.addCell(PdfBlocks.headCell(fonts, "Item", Element.ALIGN_LEFT));
        items.addCell(PdfBlocks.headCell(fonts, "SKU", Element.ALIGN_LEFT));
        items.addCell(PdfBlocks.headCell(fonts, "Qty", Element.ALIGN_RIGHT));
        items.addCell(PdfBlocks.headCell(fonts, "Unit price", Element.ALIGN_RIGHT));
        items.addCell(PdfBlocks.headCell(fonts, "Amount", Element.ALIGN_RIGHT));
        int n = 1;
        for (OrderForDocument.Item item : o.items()) {
            items.addCell(PdfBlocks.cell(fonts.phrase(Integer.toString(n++), Style.of(9)), Element.ALIGN_LEFT));
            items.addCell(PdfBlocks.cell(fonts.phrase(PdfBlocks.itemName(item), Style.of(10)), Element.ALIGN_LEFT));
            items.addCell(PdfBlocks.cell(fonts.phrase(item.sku(), Style.of(9).withColor(PdfBlocks.MUTED)), Element.ALIGN_LEFT));
            items.addCell(PdfBlocks.cell(fonts.phrase(Integer.toString(item.quantity()), Style.of(10)), Element.ALIGN_RIGHT));
            items.addCell(PdfBlocks.cell(fonts.phrase(Taka.format(item.unitPrice()), Style.of(10)), Element.ALIGN_RIGHT));
            items.addCell(PdfBlocks.cell(fonts.phrase(Taka.format(item.lineTotal()), Style.of(10)), Element.ALIGN_RIGHT));
        }
        items.setSpacingAfter(10);
        doc.add(items);

        // Totals: kept together on one page.
        PdfPTable totals = new PdfPTable(new float[] {60, 40});
        totals.setWidthPercentage(50);
        totals.setHorizontalAlignment(Element.ALIGN_RIGHT);
        totals.setKeepTogether(true);
        totalRow(totals, fonts, "Subtotal", Taka.format(o.subtotal()), false);
        if (o.discount() > 0) {
            totalRow(totals, fonts, "Discount", Taka.deduction(o.discount()), false);
        }
        totalRow(totals, fonts, "Delivery charge", Taka.format(o.deliveryCharge()), false);
        totalRow(totals, fonts, "Total", Taka.format(o.total()), true);
        if (o.advancePaid() > 0) {
            totalRow(totals, fonts, "Advance paid", Taka.deduction(o.advancePaid()), false);
        }
        totalRow(totals, fonts, "To pay on delivery", Taka.format(o.codAmount()), true);
        totals.setSpacingAfter(18);
        doc.add(totals);

        PdfPTable foot = new PdfPTable(new float[] {50, 50});
        foot.setWidthPercentage(100);
        foot.setKeepTogether(true);
        PdfPCell thanks = PdfBlocks.plain();
        thanks.addElement(fonts.phrase("Thank you for your order.", Style.of(10)));
        foot.addCell(thanks);
        PdfPCell printed = PdfBlocks.plain();
        org.openpdf.text.Paragraph p = new org.openpdf.text.Paragraph(
                fonts.phrase("Printed " + PdfBlocks.dateTime(printedAt), Style.of(8).withColor(PdfBlocks.MUTED)));
        p.setAlignment(Element.ALIGN_RIGHT);
        printed.addElement(p);
        foot.addCell(printed);
        doc.add(foot);
    }

    private static void totalRow(PdfPTable table, InvoiceFonts fonts, String label, String amount, boolean strong) {
        Style style = strong ? Style.bold(11) : Style.of(10);
        PdfPCell l = PdfBlocks.cell(fonts.phrase(label, style), Element.ALIGN_LEFT);
        PdfPCell r = PdfBlocks.cell(fonts.phrase(amount, style), Element.ALIGN_RIGHT);
        if (!strong) {
            l.setBorder(PdfPCell.NO_BORDER);
            r.setBorder(PdfPCell.NO_BORDER);
        }
        table.addCell(l);
        table.addCell(r);
    }
}
