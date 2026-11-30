package com.sellerdesk.invoice.service;

import java.io.ByteArrayOutputStream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.openpdf.text.Document;
import org.openpdf.text.PageSize;
import org.openpdf.text.Paragraph;
import org.openpdf.text.pdf.PdfWriter;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * At startup, renders one line of shaped Bangla into a throwaway PDF (docs/modules/INVOICE.md
 * §4.3). Proves that the bundled fonts and the JDK's font code (freetype, fontconfig on Alpine)
 * work in this runtime. The CI Docker smoke test looks for {@link #OK} in the log, so an image
 * that cannot print never reaches production unnoticed.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PdfFontsSelfCheck {

    static final String OK = "PDF fonts ready (Bangla shaping on)";

    private final InvoiceFonts fonts;

    @EventListener(ApplicationReadyEvent.class)
    public void check() {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Document doc = new Document(PageSize.A6);
            PdfWriter.getInstance(doc, out);
            doc.open();
            doc.add(new Paragraph(fonts.phrase("ক্ষ শ্রী কি র্ক ঢাকা ৳1,250", InvoiceFonts.Style.of(10))));
            doc.close();
            log.info("{}: {} bytes", OK, out.size());
        } catch (Exception | LinkageError e) {
            log.error("PDF fonts not usable, invoices and packing slips will fail: {}", e.toString());
        }
    }
}
