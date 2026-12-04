package com.sellerdesk.realtime.service;

import com.sellerdesk.common.security.Permission;
import java.io.IOException;
import java.time.Instant;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.PingMessage;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

/**
 * One authenticated socket in {@link ShopSessionRegistry}.
 *
 * <p>{@code shopId}, {@code userId}, {@code permissions} and {@code tokenVersion} come only from
 * the server-side ticket record (docs/modules/REALTIME.md §3 step 7), never from the client.
 * The socket is wrapped in a {@code ConcurrentWebSocketSessionDecorator} by the handler, so
 * several threads (event executor, sweeper) can send safely.
 */
@Slf4j
public final class RealtimeSession {

    private final WebSocketSession socket;
    private final String shopId;
    private final String userId;
    private final Set<Permission> permissions;
    private final int tokenVersion;
    private final Instant connectedAt;
    private volatile Instant lastPongAt;

    public RealtimeSession(WebSocketSession socket, String shopId, String userId, Set<Permission> permissions,
                           int tokenVersion, Instant connectedAt) {
        this.socket = socket;
        this.shopId = shopId;
        this.userId = userId;
        this.permissions = Set.copyOf(permissions);
        this.tokenVersion = tokenVersion;
        this.connectedAt = connectedAt;
        this.lastPongAt = connectedAt;
    }

    public String id() {
        return socket.getId();
    }

    public String shopId() {
        return shopId;
    }

    public String userId() {
        return userId;
    }

    public Set<Permission> permissions() {
        return permissions;
    }

    public int tokenVersion() {
        return tokenVersion;
    }

    public Instant connectedAt() {
        return connectedAt;
    }

    public Instant lastPongAt() {
        return lastPongAt;
    }

    public void pongReceived(Instant at) {
        this.lastPongAt = at;
    }

    public boolean isOpen() {
        return socket.isOpen();
    }

    /** @return false when the socket is closed or the send failed (caller removes the session) */
    public boolean sendText(String json) {
        if (!socket.isOpen()) {
            return false;
        }
        try {
            socket.sendMessage(new TextMessage(json));
            return true;
        } catch (IOException | RuntimeException e) {
            log.debug("Realtime send failed for session {}: {}", id(), e.getMessage());
            return false;
        }
    }

    public boolean ping() {
        if (!socket.isOpen()) {
            return false;
        }
        try {
            socket.sendMessage(new PingMessage());
            return true;
        } catch (IOException | RuntimeException e) {
            log.debug("Realtime ping failed for session {}: {}", id(), e.getMessage());
            return false;
        }
    }

    public void close(CloseStatus status) {
        try {
            socket.close(status);
        } catch (IOException | RuntimeException e) {
            log.debug("Realtime close failed for session {}: {}", id(), e.getMessage());
        }
    }
}
