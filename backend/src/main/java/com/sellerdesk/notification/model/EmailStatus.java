package com.sellerdesk.notification.model;

import java.time.Instant;

/**
 * What happened to the email of a notification (docs/modules/NOTIFICATIONS.md §6).
 *
 * @param error the exception class on failure (never the message: it may contain addresses)
 */
public record EmailStatus(State status, Instant at, String error) {

    public enum State {
        SENT,
        FAILED,
        /** Opted in, but there was no address to send to. */
        SKIPPED
    }
}
