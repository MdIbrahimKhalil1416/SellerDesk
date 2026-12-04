package com.sellerdesk.realtime.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.sellerdesk.common.security.Permission;
import com.sellerdesk.common.security.Role;
import com.sellerdesk.realtime.FakeWebSocketSession;
import com.sellerdesk.realtime.config.RealtimeProperties;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import tools.jackson.databind.json.JsonMapper;

class RealtimeWebSocketHandlerTest {

    private final RealtimeTicketService tickets = mock(RealtimeTicketService.class);
    private final RealtimeAccessCheck accessCheck = mock(RealtimeAccessCheck.class);
    private final ShopSessionRegistry registry = mock(ShopSessionRegistry.class);
    private final RealtimeProperties properties = new RealtimeProperties(true, List.of(), Duration.ofSeconds(30),
            Duration.ofMillis(200), Duration.ofSeconds(25), Duration.ofMinutes(15));
    private final RealtimeWebSocketHandler handler = new RealtimeWebSocketHandler(tickets, accessCheck, registry,
            properties, JsonMapper.builder().build(), Clock.systemUTC());

    private static final RealtimeTicketService.TicketEntry ENTRY = new RealtimeTicketService.TicketEntry(
            "u1", "shopA", Role.SHOP_OWNER, Set.of(Permission.ORDER_VIEW), 2);

    @AfterEach
    void stop() {
        handler.shutdown();
    }

    private FakeWebSocketSession connect() {
        FakeWebSocketSession s = new FakeWebSocketSession();
        handler.afterConnectionEstablished(s);
        return s;
    }

    @Test
    void validTicketJoinsTheTicketsShopAndGetsReady() {
        when(tickets.consume("t1")).thenReturn(Optional.of(ENTRY));
        when(accessCheck.check("u1", "shopA", 2)).thenReturn(Optional.empty());
        FakeWebSocketSession s = connect();

        handler.handleTextMessage(s, new TextMessage("{\"type\":\"auth\",\"ticket\":\"t1\"}"));

        assertThat(s.texts()).containsExactly("{\"type\":\"ready\"}");
        assertThat(s.isOpen()).isTrue();
        verify(registry).register(org.mockito.ArgumentMatchers.argThat(rs ->
                rs.shopId().equals("shopA") && rs.userId().equals("u1") && rs.tokenVersion() == 2));
    }

    @Test
    void shopIdInTheAuthMessageIsIgnored() {
        when(tickets.consume("t1")).thenReturn(Optional.of(ENTRY));
        when(accessCheck.check("u1", "shopA", 2)).thenReturn(Optional.empty());
        FakeWebSocketSession s = connect();

        handler.handleTextMessage(s, new TextMessage("{\"type\":\"auth\",\"ticket\":\"t1\",\"shopId\":\"shopB\"}"));

        verify(registry).register(org.mockito.ArgumentMatchers.argThat(rs -> rs.shopId().equals("shopA")));
    }

    @Test
    void unknownTicketCloses4401() {
        when(tickets.consume(any())).thenReturn(Optional.empty());
        FakeWebSocketSession s = connect();
        handler.handleTextMessage(s, new TextMessage("{\"type\":\"auth\",\"ticket\":\"bad\"}"));
        assertThat(s.closeStatus().getCode()).isEqualTo(4401);
        verify(registry, never()).register(any());
    }

    @Test
    void firstMessageOtherThanAuthCloses4401() {
        FakeWebSocketSession s = connect();
        handler.handleTextMessage(s, new TextMessage("{\"type\":\"ping\"}"));
        assertThat(s.closeStatus().getCode()).isEqualTo(4401);
    }

    @Test
    void garbageCloses4401() {
        FakeWebSocketSession s = connect();
        handler.handleTextMessage(s, new TextMessage("not json"));
        assertThat(s.closeStatus().getCode()).isEqualTo(4401);
    }

    @Test
    void suspendedShopCloses4403() {
        when(tickets.consume("t1")).thenReturn(Optional.of(ENTRY));
        when(accessCheck.check("u1", "shopA", 2)).thenReturn(Optional.of(RealtimeCloseCodes.SHOP_SUSPENDED));
        FakeWebSocketSession s = connect();
        handler.handleTextMessage(s, new TextMessage("{\"type\":\"auth\",\"ticket\":\"t1\"}"));
        assertThat(s.closeStatus().getCode()).isEqualTo(4403);
        verify(registry, never()).register(any());
    }

    @Test
    void noAuthWithinTimeoutCloses4401() throws InterruptedException {
        FakeWebSocketSession s = connect();
        assertThat(s.awaitClose(Duration.ofSeconds(2))).extracting(CloseStatus::getCode).isEqualTo(4401);
    }

    @Test
    void afterAuthPingIsAnsweredAndOtherMessagesIgnored() throws InterruptedException {
        when(tickets.consume("t1")).thenReturn(Optional.of(ENTRY));
        when(accessCheck.check("u1", "shopA", 2)).thenReturn(Optional.empty());
        FakeWebSocketSession s = connect();
        handler.handleTextMessage(s, new TextMessage("{\"type\":\"auth\",\"ticket\":\"t1\"}"));

        handler.handleTextMessage(s, new TextMessage("{\"type\":\"ping\"}"));
        handler.handleTextMessage(s, new TextMessage("{\"type\":\"subscribe\",\"shopId\":\"shopB\"}"));
        handler.handleTextMessage(s, new TextMessage("{\"type\":\"auth\",\"ticket\":\"t2\"}"));

        assertThat(s.texts()).containsExactly("{\"type\":\"ready\"}", "{\"type\":\"pong\"}");
        Thread.sleep(400); // past the auth timeout: an authenticated socket stays open
        assertThat(s.isOpen()).isTrue();
    }

    @Test
    void oversizedMessageIsRefused() {
        FakeWebSocketSession s = connect();
        handler.handleTextMessage(s, new TextMessage("{\"type\":\"auth\",\"ticket\":\"" + "x".repeat(2000) + "\"}"));
        assertThat(s.closeStatus()).isEqualTo(CloseStatus.TOO_BIG_TO_PROCESS);
    }

    @Test
    void closedSocketLeavesTheRegistry() {
        when(tickets.consume("t1")).thenReturn(Optional.of(ENTRY));
        when(accessCheck.check("u1", "shopA", 2)).thenReturn(Optional.empty());
        FakeWebSocketSession s = connect();
        handler.handleTextMessage(s, new TextMessage("{\"type\":\"auth\",\"ticket\":\"t1\"}"));
        handler.afterConnectionClosed(s, CloseStatus.NORMAL);
        verify(registry).remove(any());
    }
}
