package com.sellerdesk.notification.model;

/**
 * Where a notification points. The frontend builds the URL from {@code kind} and {@code id}; the
 * backend never stores a URL.
 *
 * @param id the record's id; {@code null} for {@code DASHBOARD} / {@code INVENTORY}
 */
public record NotificationLink(Kind kind, String id) {

    public enum Kind {
        ORDER, RETURN, SETTLEMENT, VARIANT, INVENTORY, DASHBOARD
    }
}
