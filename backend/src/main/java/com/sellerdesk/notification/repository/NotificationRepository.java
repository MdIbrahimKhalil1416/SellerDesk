package com.sellerdesk.notification.repository;

import com.sellerdesk.notification.model.Notification;
import java.util.Optional;
import org.springframework.data.repository.Repository;

/** Simple notification queries; every method takes {@code shopId}. No delete: the TTL index cleans up. */
public interface NotificationRepository extends Repository<Notification, String> {

    Optional<Notification> findByIdAndShopId(String id, String shopId);

    /** {@code DuplicateKeyException} when the shop already has this {@code dedupeKey}. */
    Notification insert(Notification notification);
}
