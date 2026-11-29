package com.sellerdesk.notification.service;

import com.sellerdesk.auth.model.User;
import com.sellerdesk.auth.service.UserService;
import com.sellerdesk.common.security.CurrentUser;
import com.sellerdesk.notification.model.EmailStatus;
import com.sellerdesk.notification.model.Notification;
import com.sellerdesk.notification.repository.NotificationQueryRepository;
import com.sellerdesk.shop.model.ShopSettings;
import com.sellerdesk.shop.service.ShopService;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Decides whether a notification is emailed (docs/modules/NOTIFICATIONS.md §6): only some types,
 * only if the shop opted in, only to the owner's login email. Runs inside the shop's scope (the
 * caller is a job or listener in {@code SystemActorScope}); the actual sending happens on another
 * thread ({@link NotificationEmailSender}). Never throws.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationMailer {

    /** The email switches of a shop. */
    public enum Kind {
        DAILY_SUMMARY, SETTLEMENT_DIFFERENCE, LOW_STOCK_DIGEST
    }

    private final ShopService shopService;
    private final UserService userService;
    private final CurrentUser currentUser;
    private final NotificationEmailSender sender;
    private final NotificationQueryRepository queryRepository;
    private final Clock clock;

    /**
     * Emails {@code created} (one mail for all of them) if the shop opted in for {@code kind}.
     * Call only with notifications that were really created now: a duplicate never mails twice.
     */
    public void maybeEmail(Kind kind, List<Notification> created, String subject, String text) {
        if (created.isEmpty()) {
            return;
        }
        String shopId = currentUser.shopId();
        List<String> ids = created.stream().map(Notification::getId).toList();
        try {
            ShopService.NotificationProfile profile = shopService.notificationProfile();
            if (!optedIn(profile.settings().emailNotifications(), kind)) {
                return;
            }
            Optional<String> to = profile.ownerUserId() == null ? Optional.empty()
                    : userService.findInShop(profile.ownerUserId(), shopId).map(User::getEmail);
            if (to.isEmpty()) {
                queryRepository.setEmailStatus(shopId, ids, new EmailStatus(EmailStatus.State.SKIPPED, Instant.now(clock), null));
                return;
            }
            sender.send(shopId, ids, to.get(), "[SellerDesk] " + profile.shopName() + ": " + subject,
                    text + "\n\nYou get this email because it is switched on in SellerDesk > Settings > Email notifications.");
        } catch (RuntimeException e) {
            log.warn("Could not prepare the {} email for shop {}: {}", kind, shopId, e.toString());
        }
    }

    static boolean optedIn(ShopSettings.EmailNotifications settings, Kind kind) {
        return switch (kind) {
            case DAILY_SUMMARY -> settings.dailySummary();
            case SETTLEMENT_DIFFERENCE -> settings.settlementDifference();
            case LOW_STOCK_DIGEST -> settings.lowStockDigest();
        };
    }
}
