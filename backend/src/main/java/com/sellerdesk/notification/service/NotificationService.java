package com.sellerdesk.notification.service;

import com.sellerdesk.realtime.model.RealtimeEvent;
import com.sellerdesk.realtime.model.RealtimeEventType;
import org.springframework.context.ApplicationEventPublisher;
import com.sellerdesk.common.dto.PageResponse;
import com.sellerdesk.common.error.ResourceNotFoundException;
import com.sellerdesk.common.security.CurrentUser;
import com.sellerdesk.common.security.Permission;
import com.sellerdesk.common.transaction.TransactionRunner;
import com.sellerdesk.notification.dto.NotificationResponse;
import com.sellerdesk.notification.model.Notification;
import com.sellerdesk.notification.model.NotificationType;
import com.sellerdesk.notification.repository.NotificationQueryRepository;
import com.sellerdesk.notification.repository.NotificationRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.types.ObjectId;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

/**
 * In-app notifications (docs/modules/NOTIFICATIONS.md). The shop is always
 * {@link CurrentUser#shopId()}: the JWT in a request, our own shop record in a job or listener
 * ({@code SystemActorScope}).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationService {

    /** How long a notification lives before the TTL index removes it. */
    public static final Duration RETENTION = Duration.ofDays(90);
    public static final int UNREAD_CAP = 99;

    private final NotificationRepository repository;
    private final NotificationQueryRepository queryRepository;
    private final CurrentUser currentUser;
    private final TransactionRunner transactionRunner;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    // ==== Create (jobs, listeners) ========================================================

    /**
     * Creates the notification unless the shop already has one with this dedupe key.
     *
     * <p>The insert runs in its own new transaction: called from an after-commit listener, the old
     * transaction is still bound to the thread, and a plain write would try to join it. A duplicate
     * key aborts that small transaction and is reported as "already exists" (empty).
     *
     * @return the new notification, or empty if it already existed
     */
    public Optional<Notification> create(NewNotification spec) {
        Notification n = new Notification();
        n.setShopId(currentUser.shopId());
        n.setType(spec.type());
        n.setSeverity(spec.type().severity());
        n.setTitle(NotificationTexts.limit(spec.title(), NotificationTexts.MAX_TITLE));
        n.setMessage(NotificationTexts.limit(spec.message(), NotificationTexts.MAX_MESSAGE));
        n.setLink(spec.link());
        n.setRequiredPermission(spec.type().requiredPermission());
        n.setDedupeKey(spec.dedupeKey());
        Instant now = Instant.now(clock);
        n.setCreatedAt(now);
        n.setExpiresAt(now.plus(RETENTION));
        try {
            Notification saved = transactionRunner.runNew(() -> repository.insert(n));
            // Committed already (own transaction): the live signal goes out at once (REALTIME.md §4).
            events.publishEvent(new RealtimeEvent(n.getShopId(), RealtimeEventType.NOTIFICATION_CREATED,
                    saved == null ? n.getId() : saved.getId(), n.getRequiredPermission()));
            return Optional.of(saved);
        } catch (DuplicateKeyException e) {
            return Optional.empty();
        }
    }

    // ==== Read (endpoints) ================================================================

    public PageResponse<NotificationResponse> list(boolean unreadOnly, int page, int size) {
        String shopId = currentUser.shopId();
        String userId = currentUser.userId();
        Set<Permission> visible = visiblePermissions();
        if (visible.isEmpty()) {
            return PageResponse.of(List.of(), page, size, 0);
        }
        NotificationQueryRepository.ListResult result = queryRepository.list(shopId, visible, unreadOnly ? userId : null, page, size);
        return PageResponse.of(result.content().stream().map(n -> NotificationResponse.from(n, userId)).toList(), page, size,
                result.totalElements());
    }

    public long unreadCount() {
        Set<Permission> visible = visiblePermissions();
        return visible.isEmpty() ? 0 : queryRepository.countUnread(currentUser.shopId(), visible, currentUser.userId(), UNREAD_CAP);
    }

    /** Idempotent. Unknown, another shop's, or a type the user may not see → 404. */
    public NotificationResponse markRead(String notificationId) {
        String shopId = currentUser.shopId();
        String userId = currentUser.userId();
        Set<Permission> visible = visiblePermissions();
        if (notificationId == null || !ObjectId.isValid(notificationId) || visible.isEmpty()
                || !queryRepository.markRead(shopId, visible, notificationId, userId)) {
            throw notFound();
        }
        return repository.findByIdAndShopId(notificationId, shopId).map(n -> NotificationResponse.from(n, userId))
                .orElseThrow(NotificationService::notFound);
    }

    public long markAllRead() {
        Set<Permission> visible = visiblePermissions();
        return visible.isEmpty() ? 0 : queryRepository.markAllRead(currentUser.shopId(), visible, currentUser.userId());
    }

    /** The types' permissions this user has: only those notifications are listed. */
    private Set<Permission> visiblePermissions() {
        Set<Permission> result = EnumSet.noneOf(Permission.class);
        List<Permission> needed = new ArrayList<>(Arrays.stream(NotificationType.values())
                .map(NotificationType::requiredPermission).distinct().toList());
        for (Permission p : needed) {
            if (currentUser.hasPermission(p)) {
                result.add(p);
            }
        }
        return result;
    }

    private static ResourceNotFoundException notFound() {
        return new ResourceNotFoundException("NOT_FOUND", "Notification not found");
    }
}
