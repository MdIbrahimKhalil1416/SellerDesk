package com.sellerdesk.notification.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.sellerdesk.auth.model.User;
import com.sellerdesk.auth.service.UserService;
import com.sellerdesk.common.mail.EmailSender;
import com.sellerdesk.common.security.CurrentUser;
import com.sellerdesk.notification.model.EmailStatus;
import com.sellerdesk.notification.model.Notification;
import com.sellerdesk.notification.repository.NotificationQueryRepository;
import com.sellerdesk.shop.model.ShopSettings;
import com.sellerdesk.shop.service.ShopService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** Email opt-in and failure handling (docs/modules/NOTIFICATIONS.md §6): mail never breaks the caller. */
class NotificationEmailTest {

    private static final String SHOP = new ObjectId().toHexString();
    private static final String OWNER = new ObjectId().toHexString();
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-29T02:00:00Z"), ZoneOffset.UTC);

    private final NotificationQueryRepository queryRepository = mock(NotificationQueryRepository.class);

    private static Notification notification() {
        Notification n = new Notification();
        n.setId(new ObjectId().toHexString());
        return n;
    }

    @Nested
    class Sender {

        private final EmailSender emailSender = mock(EmailSender.class);
        private final NotificationEmailSender sender = new NotificationEmailSender(emailSender, queryRepository, CLOCK);

        @Test
        void successIsRecordedAsSent() {
            sender.send(SHOP, List.of("n1"), "owner@example.com", "Subject", "Text");
            ArgumentCaptor<EmailStatus> status = ArgumentCaptor.forClass(EmailStatus.class);
            verify(queryRepository).setEmailStatus(eq(SHOP), eq(List.of("n1")), status.capture());
            assertThat(status.getValue().status()).isEqualTo(EmailStatus.State.SENT);
        }

        @Test
        void aMailFailureIsRecordedAndNeverThrown() {
            doThrow(new org.springframework.mail.MailSendException("smtp down")).when(emailSender).send(any(), any(), any());

            assertThatCode(() -> sender.send(SHOP, List.of("n1"), "owner@example.com", "Subject", "Text")).doesNotThrowAnyException();

            ArgumentCaptor<EmailStatus> status = ArgumentCaptor.forClass(EmailStatus.class);
            verify(queryRepository).setEmailStatus(eq(SHOP), eq(List.of("n1")), status.capture());
            assertThat(status.getValue().status()).isEqualTo(EmailStatus.State.FAILED);
            assertThat(status.getValue().error()).isEqualTo("MailSendException");
        }

        @Test
        void evenRecordingTheStatusMayFail() {
            doThrow(new IllegalStateException("db down")).when(queryRepository).setEmailStatus(any(), any(), any());
            assertThatCode(() -> sender.send(SHOP, List.of("n1"), "a@b.c", "S", "T")).doesNotThrowAnyException();
        }
    }

    @Nested
    class Mailer {

        private final ShopService shopService = mock(ShopService.class);
        private final UserService userService = mock(UserService.class);
        private final CurrentUser currentUser = mock(CurrentUser.class);
        private final NotificationEmailSender sender = mock(NotificationEmailSender.class);
        private final NotificationMailer mailer = new NotificationMailer(shopService, userService, currentUser, sender,
                queryRepository, CLOCK);

        private void shop(boolean dailySummary) {
            when(currentUser.shopId()).thenReturn(SHOP);
            when(shopService.notificationProfile()).thenReturn(new ShopService.NotificationProfile("Rahim Fashion", OWNER,
                    new ShopSettings(6_000, 12_000, 5, "SD", 24, new ShopSettings.EmailNotifications(dailySummary, false, false))));
        }

        @Test
        void notOptedInSendsNothing() {
            shop(false);
            mailer.maybeEmail(NotificationMailer.Kind.DAILY_SUMMARY, List.of(notification()), "S", "T");
            verify(sender, never()).send(any(), anyList(), any(), any(), any());
        }

        @Test
        void optedInGoesToTheOwnersLoginEmail() {
            shop(true);
            User owner = new User();
            owner.setEmail("owner@example.com");
            when(userService.findInShop(OWNER, SHOP)).thenReturn(Optional.of(owner));

            mailer.maybeEmail(NotificationMailer.Kind.DAILY_SUMMARY, List.of(notification()), "Daily summary", "Text");

            verify(sender).send(eq(SHOP), anyList(), eq("owner@example.com"), eq("[SellerDesk] Rahim Fashion: Daily summary"),
                    anyString());
        }

        @Test
        void noOwnerEmailIsSkippedAndAnyFailureIsSwallowed() {
            shop(true);
            when(userService.findInShop(OWNER, SHOP)).thenReturn(Optional.empty());
            mailer.maybeEmail(NotificationMailer.Kind.DAILY_SUMMARY, List.of(notification()), "S", "T");
            ArgumentCaptor<EmailStatus> status = ArgumentCaptor.forClass(EmailStatus.class);
            verify(queryRepository).setEmailStatus(eq(SHOP), anyList(), status.capture());
            assertThat(status.getValue().status()).isEqualTo(EmailStatus.State.SKIPPED);

            when(shopService.notificationProfile()).thenThrow(new IllegalStateException("shop gone"));
            assertThatCode(() -> mailer.maybeEmail(NotificationMailer.Kind.DAILY_SUMMARY, List.of(notification()), "S", "T"))
                    .doesNotThrowAnyException();
        }

        @Test
        void nothingCreatedMeansNoMail() {
            mailer.maybeEmail(NotificationMailer.Kind.DAILY_SUMMARY, List.of(), "S", "T");
            verify(shopService, never()).notificationProfile();
        }
    }
}
