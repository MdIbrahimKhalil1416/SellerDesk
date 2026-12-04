package com.sellerdesk.realtime.service;

import com.sellerdesk.realtime.config.RealtimeProperties;
import jakarta.annotation.PreDestroy;
import java.time.Clock;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.PongMessage;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * The {@code /ws/events} endpoint (docs/modules/REALTIME.md §3).
 *
 * <ol>
 *   <li>Connect: nothing is trusted yet. A timer closes the socket with {@code 4401} unless an
 *       {@code auth} message arrives within 5 s.</li>
 *   <li>{@code {"type":"auth","ticket":"..."}}: the ticket is removed from the cache (one-time),
 *       the user is re-checked, and the session joins <b>its ticket's</b> shop group.</li>
 *   <li>After that only {@code {"type":"ping"}} is answered ({@code pong}); everything else is ignored.</li>
 * </ol>
 * The ticket is never logged; log lines carry the session id only.
 */
@Slf4j
@Component
public class RealtimeWebSocketHandler extends TextWebSocketHandler {

    private static final int SEND_TIME_LIMIT_MS = 5_000;
    private static final int SEND_BUFFER_LIMIT = 64 * 1024;
    private static final int MAX_CLIENT_MESSAGE = 1024;

    private final RealtimeTicketService tickets;
    private final RealtimeAccessCheck accessCheck;
    private final ShopSessionRegistry registry;
    private final RealtimeProperties properties;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    /** Sockets that are open but not authenticated yet, with their auth timer. */
    private final Map<String, ScheduledFuture<?>> pending = new ConcurrentHashMap<>();
    /** Authenticated sockets by WebSocket session id. */
    private final Map<String, RealtimeSession> authenticated = new ConcurrentHashMap<>();
    private final ScheduledExecutorService timers = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "realtime-auth-timeout");
        t.setDaemon(true);
        return t;
    });

    public RealtimeWebSocketHandler(RealtimeTicketService tickets, RealtimeAccessCheck accessCheck,
                                    ShopSessionRegistry registry, RealtimeProperties properties,
                                    ObjectMapper objectMapper, Clock clock) {
        this.tickets = tickets;
        this.accessCheck = accessCheck;
        this.registry = registry;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @PreDestroy
    void shutdown() {
        timers.shutdownNow();
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession raw) {
        WebSocketSession session = new ConcurrentWebSocketSessionDecorator(raw, SEND_TIME_LIMIT_MS, SEND_BUFFER_LIMIT);
        ScheduledFuture<?> timer = timers.schedule(() -> {
            if (pending.remove(raw.getId()) != null) {
                log.debug("Realtime session {} sent no auth in time", raw.getId());
                closeQuietly(session, RealtimeCloseCodes.UNAUTHORIZED);
            }
        }, properties.authTimeout().toMillis(), TimeUnit.MILLISECONDS);
        pending.put(raw.getId(), timer);
        raw.getAttributes().put(DECORATED, session);
    }

    private static final String DECORATED = RealtimeWebSocketHandler.class.getName() + ".DECORATED";

    @Override
    protected void handleTextMessage(WebSocketSession raw, TextMessage message) {
        WebSocketSession session = decorated(raw);
        if (message.getPayloadLength() > MAX_CLIENT_MESSAGE) {
            // Client messages are tiny ({"type":"auth"...}, {"type":"ping"}); anything big is abuse.
            pending.remove(raw.getId());
            closeQuietly(session, CloseStatus.TOO_BIG_TO_PROCESS);
            return;
        }
        String type;
        JsonNode body;
        try {
            body = objectMapper.readTree(message.getPayload());
            type = body.path("type").asString("");
        } catch (RuntimeException e) {
            if (pending.containsKey(raw.getId())) {
                rejectPending(raw, session, RealtimeCloseCodes.UNAUTHORIZED);
            }
            return;
        }

        RealtimeSession known = authenticated.get(raw.getId());
        if (known != null) {
            if ("ping".equals(type)) {
                known.sendText("{\"type\":\"pong\"}");
            }
            return; // anything else after auth is ignored
        }
        if (!pending.containsKey(raw.getId())) {
            return; // already being closed
        }
        if (!"auth".equals(type)) {
            rejectPending(raw, session, RealtimeCloseCodes.UNAUTHORIZED);
            return;
        }
        authenticate(raw, session, body.path("ticket").asString(null));
    }

    private void authenticate(WebSocketSession raw, WebSocketSession session, String ticket) {
        Optional<RealtimeTicketService.TicketEntry> entry = tickets.consume(ticket);
        if (entry.isEmpty()) {
            log.debug("Realtime session {}: ticket unknown, expired or reused", raw.getId());
            rejectPending(raw, session, RealtimeCloseCodes.UNAUTHORIZED);
            return;
        }
        RealtimeTicketService.TicketEntry t = entry.get();
        Optional<CloseStatus> denied = accessCheck.check(t.userId(), t.shopId(), t.tokenVersion());
        if (denied.isPresent()) {
            rejectPending(raw, session, denied.get());
            return;
        }
        ScheduledFuture<?> timer = pending.remove(raw.getId());
        if (timer == null) {
            return; // the auth timeout won the race and closed the socket
        }
        timer.cancel(false);
        RealtimeSession rs = new RealtimeSession(session, t.shopId(), t.userId(), t.permissions(), t.tokenVersion(),
                clock.instant());
        authenticated.put(raw.getId(), rs);
        registry.register(rs);
        rs.sendText("{\"type\":\"ready\"}");
        log.debug("Realtime session {} joined shop {}", raw.getId(), t.shopId());
    }

    @Override
    protected void handlePongMessage(WebSocketSession raw, PongMessage message) {
        RealtimeSession rs = authenticated.get(raw.getId());
        if (rs != null) {
            rs.pongReceived(clock.instant());
        }
    }

    @Override
    public void handleTransportError(WebSocketSession raw, Throwable exception) {
        log.debug("Realtime transport error on session {}: {}", raw.getId(), exception.getMessage());
    }

    @Override
    public void afterConnectionClosed(WebSocketSession raw, CloseStatus status) {
        ScheduledFuture<?> timer = pending.remove(raw.getId());
        if (timer != null) {
            timer.cancel(false);
        }
        RealtimeSession rs = authenticated.remove(raw.getId());
        if (rs != null) {
            registry.remove(rs);
        }
    }

    private void rejectPending(WebSocketSession raw, WebSocketSession session, CloseStatus status) {
        ScheduledFuture<?> timer = pending.remove(raw.getId());
        if (timer != null) {
            timer.cancel(false);
        }
        closeQuietly(session, status);
    }

    private static WebSocketSession decorated(WebSocketSession raw) {
        Object d = raw.getAttributes().get(DECORATED);
        return d instanceof WebSocketSession s ? s : raw;
    }

    private static void closeQuietly(WebSocketSession session, CloseStatus status) {
        try {
            session.close(status);
        } catch (Exception e) {
            // already closed
        }
    }
}
