package com.sellerdesk.realtime;

import java.net.InetSocketAddress;
import java.net.URI;
import java.security.Principal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.http.HttpHeaders;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.PingMessage;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketExtension;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;

/**
 * In-memory socket for driving {@code RealtimeWebSocketHandler} without a network: records the
 * text messages sent to it and the close status.
 */
public class FakeWebSocketSession implements WebSocketSession {

    private final String id = UUID.randomUUID().toString();
    private final Map<String, Object> attributes = new ConcurrentHashMap<>();
    private final List<String> texts = new CopyOnWriteArrayList<>();
    private volatile int pings;
    private volatile CloseStatus closeStatus;

    public List<String> texts() {
        return texts;
    }

    /** Text messages other than {@code ready} / {@code pong}: the pushed events. */
    public List<String> events() {
        return texts.stream().filter(t -> !t.contains("\"ready\"") && !t.contains("\"pong\"")).toList();
    }

    public int pings() {
        return pings;
    }

    public CloseStatus closeStatus() {
        return closeStatus;
    }

    /** Waits up to {@code max} for {@code n} events (pushes run on another thread). */
    public List<String> awaitEvents(int n, Duration max) throws InterruptedException {
        long deadline = System.nanoTime() + max.toNanos();
        while (events().size() < n && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        return events();
    }

    public CloseStatus awaitClose(Duration max) throws InterruptedException {
        long deadline = System.nanoTime() + max.toNanos();
        while (closeStatus == null && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        return closeStatus;
    }

    @Override
    public String getId() {
        return id;
    }

    @Override
    public URI getUri() {
        return URI.create("ws://localhost/ws/events");
    }

    @Override
    public HttpHeaders getHandshakeHeaders() {
        return new HttpHeaders();
    }

    @Override
    public Map<String, Object> getAttributes() {
        return attributes;
    }

    @Override
    public Principal getPrincipal() {
        return null;
    }

    @Override
    public InetSocketAddress getLocalAddress() {
        return null;
    }

    @Override
    public InetSocketAddress getRemoteAddress() {
        return null;
    }

    @Override
    public String getAcceptedProtocol() {
        return null;
    }

    @Override
    public void setTextMessageSizeLimit(int messageSizeLimit) {
    }

    @Override
    public int getTextMessageSizeLimit() {
        return 8192;
    }

    @Override
    public void setBinaryMessageSizeLimit(int messageSizeLimit) {
    }

    @Override
    public int getBinaryMessageSizeLimit() {
        return 8192;
    }

    @Override
    public List<WebSocketExtension> getExtensions() {
        return List.of();
    }

    @Override
    public void sendMessage(WebSocketMessage<?> message) {
        if (closeStatus != null) {
            throw new IllegalStateException("closed");
        }
        if (message instanceof TextMessage t) {
            texts.add(t.getPayload());
        } else if (message instanceof PingMessage) {
            pings++;
        }
    }

    @Override
    public boolean isOpen() {
        return closeStatus == null;
    }

    @Override
    public void close() {
        close(CloseStatus.NORMAL);
    }

    @Override
    public void close(CloseStatus status) {
        if (closeStatus == null) {
            closeStatus = status;
        }
    }
}
