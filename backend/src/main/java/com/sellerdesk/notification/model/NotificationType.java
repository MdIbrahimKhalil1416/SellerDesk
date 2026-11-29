package com.sellerdesk.notification.model;

import com.sellerdesk.common.security.Permission;

/**
 * The kinds of notification (docs/modules/NOTIFICATIONS.md §2), each with its severity and the
 * permission a user needs to see it.
 */
public enum NotificationType {
    LOW_STOCK(Severity.WARNING, Permission.STOCK_VIEW),
    STALE_PENDING_ORDER(Severity.WARNING, Permission.ORDER_VIEW),
    RETURN_RECEIVED(Severity.INFO, Permission.RETURN_VIEW),
    SETTLEMENT_DIFFERENCE(Severity.WARNING, Permission.COD_VIEW),
    /** Contains money, so only for REPORT_VIEW (owner, accountant). */
    DAILY_SUMMARY(Severity.INFO, Permission.REPORT_VIEW);

    private final Severity severity;
    private final Permission requiredPermission;

    NotificationType(Severity severity, Permission requiredPermission) {
        this.severity = severity;
        this.requiredPermission = requiredPermission;
    }

    public Severity severity() {
        return severity;
    }

    public Permission requiredPermission() {
        return requiredPermission;
    }
}
