package com.sellerdesk.customer.service;

import java.text.NumberFormat;
import java.util.Locale;

/** Human-readable reason strings for each risk rule (docs/modules/RISK.md §3, §6). */
public final class RiskReasons {

    private RiskReasons() {
    }

    public static String rtoHigh(int returned, int finished) {
        int pct = roundedPercent(returned, finished);
        return returned + " of " + finished + " delivered parcels were returned (" + pct + "%)";
    }

    public static String rtoMedium(int returned, int finished) {
        int pct = roundedPercent(returned, finished);
        return returned + " of " + finished + " parcels returned (" + pct + "%)";
    }

    public static String cancelHigh(int cancelled, int total) {
        return cancelled + " of " + total + " orders cancelled";
    }

    public static String newCustomer() {
        return "No delivered order yet";
    }

    public static String highCod(long codPoisha, long thresholdPoisha) {
        return "Cash on delivery " + formatTaka(codPoisha) + " is above " + formatTaka(thresholdPoisha);
    }

    public static String noAdvanceHighCod() {
        return "No advance on a high COD order";
    }

    public static String openOrders(long openOrders) {
        return openOrders + " other " + (openOrders == 1 ? "order is" : "orders are") + " still open";
    }

    public static String recentReturn(int daysAgo) {
        if (daysAgo <= 0) {
            return "Returned a parcel today";
        }
        return "Returned a parcel " + daysAgo + (daysAgo == 1 ? " day ago" : " days ago");
    }

    public static String flagRequireAdvance(String reason) {
        return reason == null || reason.isBlank()
                ? "Manual flag: advance payment required"
                : "Manual flag: advance payment required — " + reason;
    }

    public static String flagBlocked(String reason) {
        return reason == null || reason.isBlank()
                ? "Manual flag: customer is blocked"
                : "Manual flag: customer is blocked — " + reason;
    }

    private static int roundedPercent(int part, int whole) {
        return (int) ((part * 100L + whole / 2L) / whole);
    }

    private static String formatTaka(long poisha) {
        NumberFormat fmt = NumberFormat.getIntegerInstance(Locale.US);
        long taka = poisha / 100L;
        long rem = Math.abs(poisha % 100L);
        if (rem == 0) {
            return "৳" + fmt.format(taka);
        }
        return "৳" + fmt.format(taka) + "." + (rem < 10 ? "0" + rem : rem);
    }
}
