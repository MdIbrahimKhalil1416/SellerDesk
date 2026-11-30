package com.sellerdesk.invoice.service;

import com.sellerdesk.common.model.Address;
import com.sellerdesk.invoice.service.InvoiceFonts.Style;
import com.sellerdesk.order.model.OrderStatus;
import com.sellerdesk.order.service.OrderForDocument;
import com.sellerdesk.shop.service.ShopService;
import java.awt.Color;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.openpdf.text.Document;
import org.openpdf.text.DocumentException;
import org.openpdf.text.Element;
import org.openpdf.text.Image;
import org.openpdf.text.Phrase;
import org.openpdf.text.Rectangle;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;

/**
 * Building blocks shared by the invoice and the packing slip (docs/modules/INVOICE.md §2, §5):
 * page header, address text, table cells, dates. All dates in Asia/Dhaka.
 */
final class PdfBlocks {

    static final ZoneId DHAKA = ZoneId.of("Asia/Dhaka");
    static final Color MUTED = new Color(0x47, 0x55, 0x69); // slate-600
    static final Color LINE = new Color(0xCB, 0xD5, 0xE1); // slate-300
    static final Color HEAD_BG = new Color(0xF1, 0xF5, 0xF9); // slate-100
    static final Color MARK = new Color(0xB9, 0x1C, 0x1C); // red-700

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH).withZone(DHAKA);
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("d MMM yyyy HH:mm", Locale.ENGLISH)
            .withZone(DHAKA);

    private PdfBlocks() {
    }

    /** {@code 30 Nov 2026}, the Dhaka day. */
    static String date(Instant at) {
        return at == null ? "" : DATE.format(at);
    }

    /** {@code 30 Nov 2026 14:05}, Dhaka time. */
    static String dateTime(Instant at) {
        return at == null ? "" : DATE_TIME.format(at);
    }

    /** "Cotton Panjabi — L"; just the product name when the variant has no name. */
    static String itemName(OrderForDocument.Item item) {
        String variant = item.variantName();
        return variant == null || variant.isBlank() ? item.productName() : item.productName() + " — " + variant;
    }

    /** "House 12, Road 5, Mirpur, Dhaka" and, when wanted, " (landmark: …)". */
    static String address(Address a, boolean withNote) {
        if (a == null) {
            return "";
        }
        List<String> parts = new ArrayList<>();
        for (String p : new String[] {a.line(), a.area(), a.district()}) {
            if (p != null && !p.isBlank()) {
                parts.add(p.trim());
            }
        }
        String text = String.join(", ", parts);
        if (withNote && a.note() != null && !a.note().isBlank()) {
            text += " (landmark: " + a.note().trim() + ")";
        }
        return text;
    }

    /** "CANCELLED" / "RETURNED" next to the title of a closed order, else null. */
    static String statusMark(OrderStatus status) {
        return switch (status) {
            case CANCELLED -> "CANCELLED";
            case RETURNED -> "RETURNED";
            default -> null;
        };
    }

    /**
     * The page header: logo (if any) and shop details on the left, document title, order number
     * and order date on the right.
     */
    static void header(Document doc, InvoiceFonts fonts, ShopService.DocumentHeader shop, Image logo, String title,
                       OrderForDocument order, boolean withContact) throws DocumentException {
        PdfPTable table = new PdfPTable(new float[] {62, 38});
        table.setWidthPercentage(100);

        PdfPCell left = plain();
        if (logo != null) {
            Image scaled = Image.getInstance(logo);
            scaled.scaleToFit(120, 48);
            left.addElement(scaled);
        }
        left.addElement(fonts.phrase(shop.name(), Style.bold(14)));
        List<String> lines = new ArrayList<>();
        lines.add(shop.phone());
        if (withContact) {
            String addr = address(shop.address(), false);
            if (!addr.isEmpty()) {
                lines.add(addr);
            }
            if (shop.email() != null && !shop.email().isBlank()) {
                lines.add(shop.email());
            }
            if (shop.facebookPageUrl() != null && !shop.facebookPageUrl().isBlank()) {
                lines.add(shop.facebookPageUrl());
            }
        }
        for (String line : lines) {
            if (line != null && !line.isBlank()) {
                left.addElement(fonts.phrase(line, Style.of(9).withColor(MUTED)));
            }
        }
        table.addCell(left);

        PdfPCell right = plain();
        right.setHorizontalAlignment(Element.ALIGN_RIGHT);
        right.addElement(rightAligned(fonts.phrase(title, Style.bold(16))));
        String mark = statusMark(order.status());
        if (mark != null) {
            right.addElement(rightAligned(fonts.phrase(mark, Style.bold(12).withColor(MARK))));
        }
        right.addElement(rightAligned(fonts.phrase(order.orderNumber(), Style.bold(12))));
        right.addElement(rightAligned(fonts.phrase(date(order.createdAt()), Style.of(10).withColor(MUTED))));
        table.addCell(right);

        table.setSpacingAfter(10);
        doc.add(table);
        doc.add(rule());
    }

    /** A thin horizontal line across the page. */
    static PdfPTable rule() {
        PdfPTable line = new PdfPTable(1);
        line.setWidthPercentage(100);
        PdfPCell cell = new PdfPCell();
        cell.setBorder(Rectangle.BOTTOM);
        cell.setBorderColor(LINE);
        cell.setFixedHeight(1);
        line.addCell(cell);
        line.setSpacingAfter(8);
        return line;
    }

    /** A cell without border or padding around its elements. */
    static PdfPCell plain() {
        PdfPCell cell = new PdfPCell();
        cell.setBorder(Rectangle.NO_BORDER);
        cell.setPadding(0);
        return cell;
    }

    /** A table cell with text, a bottom line and some padding. */
    static PdfPCell cell(Phrase phrase, int align) {
        PdfPCell cell = new PdfPCell(phrase);
        cell.setBorder(Rectangle.BOTTOM);
        cell.setBorderColor(LINE);
        cell.setHorizontalAlignment(align);
        cell.setVerticalAlignment(Element.ALIGN_MIDDLE);
        cell.setPaddingTop(4);
        cell.setPaddingBottom(6);
        cell.setPaddingLeft(3);
        cell.setPaddingRight(3);
        return cell;
    }

    /** A header cell of an items table. */
    static PdfPCell headCell(InvoiceFonts fonts, String text, int align) {
        PdfPCell cell = cell(fonts.phrase(text, Style.bold(9).withColor(MUTED)), align);
        cell.setBackgroundColor(HEAD_BG);
        return cell;
    }

    private static org.openpdf.text.Paragraph rightAligned(Phrase phrase) {
        org.openpdf.text.Paragraph p = new org.openpdf.text.Paragraph(phrase);
        p.setAlignment(Element.ALIGN_RIGHT);
        return p;
    }
}
