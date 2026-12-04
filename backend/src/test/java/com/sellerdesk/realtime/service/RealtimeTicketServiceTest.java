package com.sellerdesk.realtime.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.sellerdesk.common.security.AppUserDetails;
import com.sellerdesk.common.security.CurrentUser;
import com.sellerdesk.common.security.Permission;
import com.sellerdesk.common.security.Role;
import com.sellerdesk.realtime.config.RealtimeProperties;
import com.sellerdesk.realtime.dto.TicketResponse;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class RealtimeTicketServiceTest {

    private final AtomicLong nanos = new AtomicLong();
    private final Cache<Object, Object> cache = Caffeine.newBuilder()
            .ticker(nanos::get)
            .expireAfterWrite(Duration.ofSeconds(30))
            .executor(Runnable::run)
            .build();
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final RealtimeProperties properties = new RealtimeProperties(true, List.of("http://localhost:5173"),
            Duration.ofSeconds(30), Duration.ofSeconds(5), Duration.ofSeconds(25), Duration.ofMinutes(15));
    private final RealtimeTicketService service = new RealtimeTicketService(cache, currentUser, properties);

    private void loggedIn(String userId, String shopId, Role role) {
        AppUserDetails user = new AppUserDetails(userId, shopId, "u@example.com", "hash", role,
                Set.of(Permission.ORDER_VIEW), true, 3);
        when(currentUser.details()).thenReturn(user);
        when(currentUser.shopId()).thenReturn(shopId);
    }

    @Test
    void ticketIsRandomUrlSafeAndExpiresIn30Seconds() {
        loggedIn("u1", "shopA", Role.SHOP_OWNER);
        TicketResponse a = service.issueTicket();
        TicketResponse b = service.issueTicket();
        assertThat(a.ticket()).matches("[A-Za-z0-9_-]{43}").isNotEqualTo(b.ticket());
        assertThat(a.expiresInSeconds()).isEqualTo(30);
    }

    @Test
    void ticketCanBeUsedOnlyOnce() {
        loggedIn("u1", "shopA", Role.SHOP_OWNER);
        String ticket = service.issueTicket().ticket();

        assertThat(service.consume(ticket)).hasValueSatisfying(t -> {
            assertThat(t.userId()).isEqualTo("u1");
            assertThat(t.shopId()).isEqualTo("shopA");
            assertThat(t.tokenVersion()).isEqualTo(3);
            assertThat(t.permissions()).containsExactly(Permission.ORDER_VIEW);
        });
        assertThat(service.consume(ticket)).isEmpty();
    }

    @Test
    void ticketExpiresAfter30Seconds() {
        loggedIn("u1", "shopA", Role.SHOP_OWNER);
        String ticket = service.issueTicket().ticket();
        nanos.addAndGet(Duration.ofSeconds(31).toNanos());
        assertThat(service.consume(ticket)).isEmpty();
    }

    @Test
    void shopIdComesFromCurrentUserTenant() {
        // details() and the tenant agree in real life; the ticket must use the tenant (JWT) value.
        AppUserDetails user = new AppUserDetails("u1", "shopA", "u@example.com", "hash", Role.SHOP_OWNER,
                Set.of(), true, 0);
        when(currentUser.details()).thenReturn(user);
        when(currentUser.shopId()).thenReturn("shopFromJwt");
        String ticket = service.issueTicket().ticket();
        assertThat(service.consume(ticket)).hasValueSatisfying(t -> assertThat(t.shopId()).isEqualTo("shopFromJwt"));
    }

    @Test
    void unknownBlankAndNullTicketsAreRejected() {
        assertThat(service.consume("nope")).isEmpty();
        assertThat(service.consume("")).isEmpty();
        assertThat(service.consume(null)).isEmpty();
    }

    @Test
    void platformAdminGetsNoTicket() {
        AppUserDetails admin = new AppUserDetails("admin", null, "a@example.com", "hash", Role.PLATFORM_ADMIN,
                Set.of(), true, 0);
        when(currentUser.details()).thenReturn(admin);
        assertThatThrownBy(service::issueTicket).isInstanceOf(AccessDeniedException.class);
        assertThat(cache.estimatedSize()).isZero();
    }
}
