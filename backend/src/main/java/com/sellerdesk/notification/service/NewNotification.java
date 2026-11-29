package com.sellerdesk.notification.service;

import com.sellerdesk.notification.model.NotificationLink;
import com.sellerdesk.notification.model.NotificationType;

/**
 * What a trigger wants to tell. The shop is not part of it: it always comes from
 * {@code TenantContext} (a request, or {@code SystemActorScope} in a job / listener).
 *
 * @param dedupeKey the same key for the same alert; a second create with it does nothing
 */
public record NewNotification(NotificationType type, String title, String message, NotificationLink link,
                              String dedupeKey) {
}
