package com.sellerdesk.notification.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.sellerdesk.common.error.ResourceNotFoundException;
import com.sellerdesk.common.security.CurrentUser;
import com.sellerdesk.common.security.Permission;
import com.sellerdesk.common.transaction.TransactionRunner;
import com.sellerdesk.notification.model.Notification;
import com.sellerdesk.notification.model.NotificationLink;
import com.sellerdesk.notification.model.NotificationType;
import com.sellerdesk.notification.model.Severity;
import com.sellerdesk.notification.repository.NotificationQueryRepository;
import com.sellerdesk.notification.repository.NotificationRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.Set;
import java.util.function.Supplier;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;

class NotificationServiceTest {

    private static final String SHOP = new ObjectId().toHexString();
    private static final String USER = new ObjectId().toHexString();
    private static final Instant NOW = Instant.parse("2026-11-29T02:00:00Z");

    private final NotificationRepository repository = mock(NotificationRepository.class);
    private final NotificationQueryRepository queryRepository = mock(NotificationQueryRepository.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final TransactionRunner transactionRunner = mock(TransactionRunner.class);
    private final NotificationService service = new NotificationService(repository, queryRepository, currentUser,
            transactionRunner, Clock.fixed(NOW, ZoneOffset.UTC), org.mockito.Mockito.mock(org.springframework.context.ApplicationEventPublisher.class));

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        when(currentUser.shopId()).thenReturn(SHOP);
        when(currentUser.userId()).thenReturn(USER);
        when(transactionRunner.runNew(any())).thenAnswer(inv -> ((Supplier<Object>) inv.getArgument(0)).get());
    }

    private static NewNotification spec() {
        return new NewNotification(NotificationType.LOW_STOCK, "Low stock: TEE-M", "Only 2 left.",
                new NotificationLink(NotificationLink.Kind.VARIANT, "v1"), "LOW_STOCK:v1:none");
    }

    @Test
    void createStoresTheShopTypeRulesAndExpiry() {
        when(repository.insert(any(Notification.class))).thenAnswer(inv -> inv.getArgument(0));

        Notification n = service.create(spec()).orElseThrow();

        assertThat(n.getShopId()).isEqualTo(SHOP);
        assertThat(n.getSeverity()).isEqualTo(Severity.WARNING);
        assertThat(n.getRequiredPermission()).isEqualTo(Permission.STOCK_VIEW);
        assertThat(n.getCreatedAt()).isEqualTo(NOW);
        assertThat(n.getExpiresAt()).isEqualTo(NOW.plus(NotificationService.RETENTION));
        assertThat(n.getReadBy()).isEmpty();
    }

    @Test
    void theSameDedupeKeyAgainCreatesNothing() {
        when(repository.insert(any(Notification.class))).thenThrow(new DuplicateKeyException("E11000"));
        assertThat(service.create(spec())).isEmpty();
    }

    @Test
    void onlyTypesTheUserMaySeeAreQueried() {
        when(currentUser.hasPermission(Permission.STOCK_VIEW)).thenReturn(true);
        when(currentUser.hasPermission(Permission.ORDER_VIEW)).thenReturn(true);
        when(queryRepository.countUnread(eq(SHOP), anyCollection(), eq(USER), eq(99))).thenReturn(7L);

        assertThat(service.unreadCount()).isEqualTo(7);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<Permission>> perms = ArgumentCaptor.forClass(Collection.class);
        verify(queryRepository).countUnread(eq(SHOP), perms.capture(), eq(USER), eq(99));
        assertThat(perms.getValue()).containsExactlyInAnyOrder(Permission.STOCK_VIEW, Permission.ORDER_VIEW);
    }

    @Test
    void aUserWithoutAnyMatchingPermissionSeesNothing() {
        assertThat(service.unreadCount()).isZero();
        assertThat(service.list(false, 0, 20).totalElements()).isZero();
        verify(queryRepository, never()).countUnread(any(), any(), any(), any(Integer.class));
    }

    @Test
    void markReadOfAnInvisibleOrUnknownNotificationIs404() {
        when(currentUser.hasPermission(Permission.STOCK_VIEW)).thenReturn(true);
        when(queryRepository.markRead(eq(SHOP), anyCollection(), anyString(), eq(USER))).thenReturn(false);
        assertThatThrownBy(() -> service.markRead(new ObjectId().toHexString())).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.markRead("not-an-id")).isInstanceOf(ResourceNotFoundException.class);
        assertThat(Set.of()).isEmpty();
    }
}
