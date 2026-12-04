package com.sellerdesk.realtime.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.sellerdesk.common.security.Permission;
import com.sellerdesk.realtime.FakeWebSocketSession;
import com.sellerdesk.realtime.model.RealtimeEvent;
import com.sellerdesk.realtime.model.RealtimeEventType;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ShopSessionRegistryTest {

    private static final Set<Permission> ALL_VIEW = EnumSet.of(Permission.ORDER_VIEW, Permission.STOCK_VIEW,
            Permission.RETURN_VIEW);

    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-03T10:00:00Z"));
    private final ShopSessionRegistry registry = new ShopSessionRegistry(clock, Duration.ofMillis(500), 2, 3);

    @AfterEach
    void stop() {
        registry.shutdown();
    }

    private FakeWebSocketSession join(String shopId, String userId, Set<Permission> permissions) {
        FakeWebSocketSession socket = new FakeWebSocketSession();
        registry.register(new RealtimeSession(socket, shopId, userId, permissions, 0, clock.instant()));
        clock.advance(Duration.ofMillis(1));
        return socket;
    }

    @Test
    void eventOfShopAReachesOnlyShopASessions() {
        FakeWebSocketSession a = join("shopA", "u1", ALL_VIEW);
        FakeWebSocketSession b = join("shopB", "u2", ALL_VIEW);

        registry.send(new RealtimeEvent("shopA", RealtimeEventType.ORDER_CHANGED, "o1"));

        assertThat(a.events()).singleElement().asString()
                .startsWith("{\"type\":\"ORDER_CHANGED\",\"id\":\"o1\",\"at\":\"");
        assertThat(b.events()).isEmpty();
    }

    @Test
    void permissionFilterSkipsUsersWithoutViewPermission() {
        FakeWebSocketSession orderOnly = join("shopA", "u1", EnumSet.of(Permission.ORDER_VIEW));
        FakeWebSocketSession all = join("shopA", "u2", ALL_VIEW);

        registry.send(new RealtimeEvent("shopA", RealtimeEventType.STOCK_CHANGED, "v1"));
        registry.send(new RealtimeEvent("shopA", RealtimeEventType.RETURN_CHANGED, "r1"));
        registry.send(new RealtimeEvent("shopA", RealtimeEventType.SHIPMENT_CHANGED, "s1"));

        assertThat(orderOnly.events()).singleElement().asString().contains("SHIPMENT_CHANGED");
        assertThat(all.events()).hasSize(3);
    }

    @Test
    void notificationUsesItsOwnRequiredPermission() {
        FakeWebSocketSession orderOnly = join("shopA", "u1", EnumSet.of(Permission.ORDER_VIEW));
        FakeWebSocketSession stock = join("shopA", "u2", EnumSet.of(Permission.STOCK_VIEW));

        registry.send(new RealtimeEvent("shopA", RealtimeEventType.NOTIFICATION_CREATED, "n1", Permission.STOCK_VIEW));
        registry.send(new RealtimeEvent("shopA", RealtimeEventType.NOTIFICATION_CREATED, "n2", null));

        assertThat(orderOnly.events()).singleElement().asString().contains("n2");
        assertThat(stock.events()).hasSize(2);
    }

    @Test
    void repeatedEventsInsideTheWindowAreMergedIntoOneTrailingPush() throws InterruptedException {
        FakeWebSocketSession a = join("shopA", "u1", ALL_VIEW);
        for (int i = 0; i < 5; i++) {
            registry.send(new RealtimeEvent("shopA", RealtimeEventType.ORDER_CHANGED, "o1"));
        }
        assertThat(a.events()).hasSize(1);
        // The trailing push fires at the end of the real-time window (scheduler uses wall time).
        assertThat(a.awaitEvents(2, Duration.ofSeconds(2))).hasSize(2);
        Thread.sleep(700);
        assertThat(a.events()).hasSize(2);
    }

    @Test
    void differentIdsAreNotMerged() {
        FakeWebSocketSession a = join("shopA", "u1", ALL_VIEW);
        registry.send(new RealtimeEvent("shopA", RealtimeEventType.ORDER_CHANGED, "o1"));
        registry.send(new RealtimeEvent("shopA", RealtimeEventType.ORDER_CHANGED, "o2"));
        registry.send(new RealtimeEvent("shopA", RealtimeEventType.STOCK_CHANGED, "o1"));
        assertThat(a.events()).hasSize(3);
    }

    @Test
    void afterTheWindowAnEventGoesOutAtOnce() {
        FakeWebSocketSession a = join("shopA", "u1", ALL_VIEW);
        registry.send(new RealtimeEvent("shopA", RealtimeEventType.ORDER_CHANGED, "o1"));
        clock.advance(Duration.ofMillis(600));
        registry.send(new RealtimeEvent("shopA", RealtimeEventType.ORDER_CHANGED, "o1"));
        assertThat(a.events()).hasSize(2);
    }

    @Test
    void closedSessionIsRemovedOnSend() {
        FakeWebSocketSession a = join("shopA", "u1", ALL_VIEW);
        a.close();
        registry.send(new RealtimeEvent("shopA", RealtimeEventType.ORDER_CHANGED, "o1"));
        assertThat(registry.size()).isZero();
    }

    @Test
    void oldestSessionsAreClosedPastThePerUserAndPerShopLimits() {
        FakeWebSocketSession u1a = join("shopA", "u1", ALL_VIEW);
        FakeWebSocketSession u1b = join("shopA", "u1", ALL_VIEW);
        FakeWebSocketSession u1c = join("shopA", "u1", ALL_VIEW); // per user max 2 → u1a closed
        assertThat(u1a.closeStatus()).isEqualTo(RealtimeCloseCodes.TOO_MANY_SESSIONS);
        assertThat(u1b.isOpen()).isTrue();

        FakeWebSocketSession u2 = join("shopA", "u2", ALL_VIEW); // shop now 3
        FakeWebSocketSession u3 = join("shopA", "u3", ALL_VIEW); // per shop max 3 → u1b closed
        assertThat(u1b.closeStatus()).isEqualTo(RealtimeCloseCodes.TOO_MANY_SESSIONS);
        assertThat(u1c.isOpen()).isTrue();
        assertThat(u2.isOpen()).isTrue();
        assertThat(u3.isOpen()).isTrue();
        assertThat(registry.size()).isEqualTo(3);
    }

    @Test
    void payloadCarriesOnlyTypeIdAndTime() {
        String json = ShopSessionRegistry.payload(
                new RealtimeEvent("shopA", RealtimeEventType.ORDER_CHANGED, "6745b2aa"), Instant.parse("2026-12-03T10:15:00Z"));
        assertThat(json).isEqualTo("{\"type\":\"ORDER_CHANGED\",\"id\":\"6745b2aa\",\"at\":\"2026-12-03T10:15:00Z\"}");
        assertThat(ShopSessionRegistry.payload(new RealtimeEvent("shopA", RealtimeEventType.ORDER_CHANGED, null),
                Instant.EPOCH)).contains("\"id\":null");
        assertThat(ShopSessionRegistry.payload(new RealtimeEvent("shopA", RealtimeEventType.ORDER_CHANGED, "a\"b"),
                Instant.EPOCH)).contains("\"id\":null");
    }

    /** A clock tests can move forward. */
    static final class MutableClock extends Clock {
        private volatile Instant now;

        MutableClock(Instant start) {
            this.now = start;
        }

        void advance(Duration d) {
            now = now.plus(d);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
