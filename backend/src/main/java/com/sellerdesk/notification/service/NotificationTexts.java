package com.sellerdesk.notification.service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Titles and messages (docs/modules/NOTIFICATIONS.md §2). Short plain English; money from integer
 * poisha with the same rules as the app ({@code ৳1,23,456.78}, Indian digit grouping, no floating
 * point anywhere).
 */
public final class NotificationTexts {

    public static final int MAX_TITLE = 120;
    public static final int MAX_MESSAGE = 500;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH);

    private NotificationTexts() {
    }

    /** {@code 12345678 → "৳1,23,456.78"}, {@code 50000 → "৳500"}, {@code -6050 → "−৳60.50"}. */
    public static String taka(long poisha) {
        if (poisha < 0) {
            // Long.MIN_VALUE cannot be negated; no real amount comes near it.
            return "−" + taka(Math.negateExact(poisha));
        }
        long whole = poisha / 100;
        long rest = poisha % 100;
        return "৳" + group(whole) + (rest == 0 ? "" : "." + (rest < 10 ? "0" : "") + rest);
    }

    /** Indian grouping: the last three digits, then pairs ({@code 1234567 → "12,34,567"}). */
    static String group(long n) {
        String digits = Long.toString(n);
        if (digits.length() <= 3) {
            return digits;
        }
        String last = digits.substring(digits.length() - 3);
        StringBuilder head = new StringBuilder(digits.substring(0, digits.length() - 3));
        for (int i = head.length() - 2; i > 0; i -= 2) {
            head.insert(i, ',');
        }
        return head + "," + last;
    }

    /** {@code 1 → "1 order"}, {@code 2 → "2 orders"}. */
    public static String count(long n, String singular) {
        return n + " " + singular + (n == 1 ? "" : "s");
    }

    public static String day(LocalDate date) {
        return DAY.format(date);
    }

    public static String limit(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max - 1) + "…";
    }
}
