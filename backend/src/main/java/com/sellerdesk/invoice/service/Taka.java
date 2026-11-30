package com.sellerdesk.invoice.service;

/**
 * Poisha → taka text for printed documents, the same rules as the frontend {@code formatTaka}
 * (docs/modules/INVOICE.md §5.2): {@code ৳} sign, Indian grouping ({@code ৳1,00,000}), decimals
 * only when not whole, {@code −} (U+2212) for negative amounts. Integer arithmetic only.
 */
public final class Taka {

    private Taka() {
    }

    /** 45000 → "৳450", 45050 → "৳450.50", 10000000 → "৳1,00,000", -6050 → "−৳60.50". */
    public static String format(long poisha) {
        if (poisha < 0) {
            // Long.MIN_VALUE cannot be negated; no real amount comes close to it.
            return "−" + format(-poisha);
        }
        long whole = poisha / 100;
        long rest = poisha % 100;
        String text = "৳" + group(Long.toString(whole));
        return rest == 0 ? text : text + "." + (rest < 10 ? "0" : "") + rest;
    }

    /** A deduction shown on an invoice line: 10000 → "−৳100". */
    public static String deduction(long poisha) {
        return poisha == 0 ? format(0) : "−" + format(poisha);
    }

    /** Indian grouping: the last three digits, then groups of two ("1234567" → "12,34,567"). */
    private static String group(String digits) {
        if (digits.length() <= 3) {
            return digits;
        }
        String head = digits.substring(0, digits.length() - 3);
        StringBuilder out = new StringBuilder();
        int first = head.length() % 2;
        if (first > 0) {
            out.append(head, 0, first);
        }
        for (int i = first; i < head.length(); i += 2) {
            if (!out.isEmpty()) {
                out.append(',');
            }
            out.append(head, i, i + 2);
        }
        return out.append(',').append(digits.substring(digits.length() - 3)).toString();
    }
}
