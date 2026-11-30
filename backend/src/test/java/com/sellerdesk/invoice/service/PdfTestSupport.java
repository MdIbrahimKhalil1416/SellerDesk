package com.sellerdesk.invoice.service;

import com.sellerdesk.common.model.Address;
import com.sellerdesk.common.model.DeliveryZone;
import com.sellerdesk.order.model.OrderStatus;
import com.sellerdesk.order.service.OrderForDocument;
import com.sellerdesk.shop.service.ShopService;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.graphics.PDXObject;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.text.PDFTextStripper;

/** Sample data and PDF reading (PDFBox) for the invoice tests. */
public final class PdfTestSupport {

    private PdfTestSupport() {
    }

    public static final ShopService.DocumentHeader SHOP = new ShopService.DocumentHeader("Rong Fashion", "01712345678",
            "hello@rong.example", new Address("House 1, Road 2", "Dhanmondi", "Dhaka", DeliveryZone.INSIDE_DHAKA, null),
            "https://facebook.com/rong", null);

    /** The order of docs/modules/INVOICE.md §2.1: subtotal 2800, discount 100, delivery 60, advance 500. */
    public static OrderForDocument sampleOrder(OrderStatus status) {
        return new OrderForDocument("o1", "SD-1042", status, Instant.parse("2026-11-29T19:30:00Z"), "রহিম উদ্দিন",
                "01812345678", new Address("বাড়ি ১২, রোড ৫", "মিরপুর", "ঢাকা", DeliveryZone.INSIDE_DHAKA, "মসজিদের পাশে"),
                List.of(new OrderForDocument.Item("কটন পাঞ্জাবি", "L", "PNJ-L", 2, 125_000, 250_000),
                        new OrderForDocument.Item("Cap", "One size", "CAP-1", 1, 30_000, 30_000)),
                280_000, 10_000, 6_000, 276_000, 50_000, 226_000, "Mock", "MCK-123");
    }

    public static OrderForDocument longOrder(int items) {
        List<OrderForDocument.Item> list = new ArrayList<>();
        long subtotal = 0;
        for (int i = 1; i <= items; i++) {
            list.add(new OrderForDocument.Item("Product " + i, "Variant", "SKU-" + i, 1, 10_000, 10_000));
            subtotal += 10_000;
        }
        return new OrderForDocument("o2", "SD-77", OrderStatus.CONFIRMED, Instant.parse("2026-11-20T06:00:00Z"), "Karim",
                "01912345678", new Address("Road 3", null, "Khulna", DeliveryZone.OUTSIDE_DHAKA, null), list, subtotal, 0,
                12_000, subtotal + 12_000, 0, subtotal + 12_000, null, null);
    }

    public static PDDocument open(byte[] pdf) throws IOException {
        return Loader.loadPDF(pdf);
    }

    /** All text, whitespace collapsed (layout adds spaces between runs). */
    public static String text(byte[] pdf) throws IOException {
        try (PDDocument doc = open(pdf)) {
            return collapse(new PDFTextStripper().getText(doc));
        }
    }

    public static String pageText(byte[] pdf, int page) throws IOException {
        try (PDDocument doc = open(pdf)) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setStartPage(page);
            stripper.setEndPage(page);
            return collapse(stripper.getText(doc));
        }
    }

    /** Names of every font used on any page (also inside form XObjects such as the footer template). */
    public static Set<String> fontNames(byte[] pdf) throws IOException {
        Set<String> names = new TreeSet<>();
        try (PDDocument doc = open(pdf)) {
            for (PDPage page : doc.getPages()) {
                collectFonts(page.getResources(), names);
            }
        }
        return names;
    }

    private static void collectFonts(PDResources resources, Set<String> names) throws IOException {
        if (resources == null) {
            return;
        }
        for (COSName name : resources.getFontNames()) {
            names.add(resources.getFont(name).getName());
        }
        for (COSName name : resources.getXObjectNames()) {
            PDXObject x = resources.getXObject(name);
            if (x instanceof PDFormXObject form) {
                collectFonts(form.getResources(), names);
            }
        }
    }

    private static String collapse(String s) {
        return s.replaceAll("\\s+", " ").trim();
    }
}
