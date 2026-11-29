package com.sellerdesk.notification.dto;

import com.sellerdesk.notification.model.Notification;
import com.sellerdesk.notification.model.NotificationLink;
import com.sellerdesk.notification.model.NotificationType;
import com.sellerdesk.notification.model.Severity;
import java.time.Instant;

/**
 * One notification for the current user. {@code read} is per user. The internal dedupe key, the
 * read list and the email status are never returned.
 */
public record NotificationResponse(String id, NotificationType type, Severity severity, String title, String message,
                                   NotificationLink link, boolean read, Instant createdAt) {

    public static NotificationResponse from(Notification n, String userId) {
        return new NotificationResponse(n.getId(), n.getType(), n.getSeverity(), n.getTitle(), n.getMessage(), n.getLink(),
                n.getReadBy() != null && n.getReadBy().contains(userId), n.getCreatedAt());
    }

    /** {@code count} is capped at 99 (the badge shows "99+"). */
    public record UnreadCount(long count) {
    }

    public record ReadAll(long updated) {
    }
}
