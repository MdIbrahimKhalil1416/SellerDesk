package com.sellerdesk.notification.service;

import com.sellerdesk.common.mail.EmailSender;
import com.sellerdesk.notification.model.EmailStatus;
import com.sellerdesk.notification.repository.NotificationQueryRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * Sends a notification email in the background (docs/modules/NOTIFICATIONS.md §6) with the
 * existing {@link EmailSender}.
 *
 * <p><b>Never breaks the caller</b>: it runs on another thread ({@code @Async}), so a slow SMTP
 * server never holds up a job or a request, and every exception is caught here. The outcome is
 * stored on the notification(s) ({@code SENT} / {@code FAILED}). No retries: the in-app
 * notification exists either way.
 *
 * <p>The mail thread has no {@code TenantContext}; everything it needs is passed in, and the
 * status update names the shop explicitly (taken from the notification just created).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationEmailSender {

    private final EmailSender emailSender;
    private final NotificationQueryRepository queryRepository;
    private final Clock clock;

    @Async
    public void send(String shopId, List<String> notificationIds, String to, String subject, String text) {
        EmailStatus status;
        try {
            emailSender.send(to, subject, text);
            status = new EmailStatus(EmailStatus.State.SENT, Instant.now(clock), null);
        } catch (RuntimeException e) {
            // Never the address or the message text in the log: only what failed.
            log.warn("Notification email for shop {} failed: {}", shopId, e.getClass().getSimpleName());
            status = new EmailStatus(EmailStatus.State.FAILED, Instant.now(clock), e.getClass().getSimpleName());
        }
        try {
            queryRepository.setEmailStatus(shopId, notificationIds, status);
        } catch (RuntimeException e) {
            log.warn("Could not record the email status for shop {}: {}", shopId, e.toString());
        }
    }
}
