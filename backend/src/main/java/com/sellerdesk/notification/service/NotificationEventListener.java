package com.sellerdesk.notification.service;

import com.sellerdesk.cod.service.SettlementPaymentRecordedEvent;
import com.sellerdesk.common.security.SystemActor;
import com.sellerdesk.common.security.SystemActorScope;
import com.sellerdesk.notification.model.Notification;
import com.sellerdesk.notification.model.NotificationLink;
import com.sellerdesk.notification.model.NotificationType;
import com.sellerdesk.returns.service.ReturnReceivedEvent;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Event-driven notifications (docs/modules/NOTIFICATIONS.md §3).
 *
 * <p><b>After the commit</b>: the alert must not exist if the business change rolled back. A
 * settlement payment is recorded without a transaction, so that listener also runs when there is
 * none ({@code fallbackExecution}).
 *
 * <p><b>Never breaks the caller</b>: everything is caught and logged. A lost alert (crash between
 * commit and listener) is accepted: the return / settlement itself shows the same facts.
 *
 * <p><b>Tenant</b>: the shop comes from the event, which comes from our own record (the return,
 * the settlement), never from a request body. {@link SystemActorScope} sets it for the duration and
 * clears it afterwards.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationEventListener {

    private final NotificationService notificationService;
    private final NotificationMailer mailer;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onReturnReceived(ReturnReceivedEvent e) {
        run(e.shopId(), "return " + e.returnId(), () -> {
            List<String> parts = new ArrayList<>();
            parts.add(NotificationTexts.count(e.restockable(), "unit") + " back on the shelf");
            if (e.damaged() > 0) {
                parts.add(e.damaged() + " damaged");
            }
            if (e.missing() > 0) {
                parts.add(e.missing() + " missing");
            }
            notificationService.create(new NewNotification(NotificationType.RETURN_RECEIVED,
                    "Return of " + e.orderNumber() + " received", String.join(", ", parts) + ".",
                    new NotificationLink(NotificationLink.Kind.RETURN, e.returnId()), "RETURN_RECEIVED:" + e.returnId()));
        });
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onSettlementPayment(SettlementPaymentRecordedEvent e) {
        if (e.difference() == 0) {
            return;
        }
        run(e.shopId(), "settlement " + e.settlementId(), () -> {
            String title = e.number() + ": courier paid " + NotificationTexts.taka(Math.abs(e.difference()))
                    + (e.difference() < 0 ? " less" : " more");
            String message = e.difference() < 0
                    ? "After " + NotificationTexts.count(e.paymentCount(), "payment") + ", the courier still owes "
                    + NotificationTexts.taka(-e.difference()) + "."
                    : "The courier paid " + NotificationTexts.taka(e.difference()) + " more than expected. Check the payout.";
            notificationService.create(new NewNotification(NotificationType.SETTLEMENT_DIFFERENCE, title, message,
                            new NotificationLink(NotificationLink.Kind.SETTLEMENT, e.settlementId()),
                            "SETTLEMENT_DIFF:" + e.settlementId() + ":" + e.paymentCount()))
                    .ifPresent(n -> mailer.maybeEmail(NotificationMailer.Kind.SETTLEMENT_DIFFERENCE, List.<Notification>of(n),
                            title, message));
        });
    }

    private static void run(String shopId, String what, Runnable work) {
        try {
            SystemActorScope.runAs(shopId, SystemActor.system(), work);
        } catch (RuntimeException ex) {
            log.warn("Could not create the notification for {} (shop {}): {}", what, shopId, ex.toString());
        }
    }
}
