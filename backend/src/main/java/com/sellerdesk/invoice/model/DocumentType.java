package com.sellerdesk.invoice.model;

/** The printable documents of an order (docs/modules/INVOICE.md §2). */
public enum DocumentType {

    /** For the customer, with prices and totals. */
    INVOICE("INVOICE", "invoice", "invoices"),
    /** For the packer and the parcel: items and quantities, no prices at all. */
    PACKING_SLIP("PACKING SLIP", "packing-slip", "packing-slips");

    private final String title;
    private final String fileStem;
    private final String bulkFileStem;

    DocumentType(String title, String fileStem, String bulkFileStem) {
        this.title = title;
        this.fileStem = fileStem;
        this.bulkFileStem = bulkFileStem;
    }

    /** Printed at the top right of the page. */
    public String title() {
        return title;
    }

    /** {@code invoice-SD-1042.pdf} */
    public String fileStem() {
        return fileStem;
    }

    /** {@code invoices-2026-11-30-1405.pdf} */
    public String bulkFileStem() {
        return bulkFileStem;
    }
}
