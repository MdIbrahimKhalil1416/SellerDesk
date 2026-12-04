package com.sellerdesk.realtime.service;

import com.sellerdesk.realtime.config.RealtimeProperties;
import com.sellerdesk.realtime.model.RealtimeEvent;
import jakarta.annotation.PreDestroy;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * The in-memory "broker" of docs/modules/REALTIME.md §2: one group of sessions per shop.
 *
 * <p>Why this is safe: a session is put into exactly one group, its own shop's, by the server at
 * auth time. The client can never pick a group, topic or shop. {@link #send} only looks at
 * {@code sessions[event.shopId()]}, so an event of shop A cannot reach a socket of shop B.
 *
 * <p>Correct for <b>one</b> backend instance only (Render today). More instances need a fan-out
 * (Redis pub/sub or change streams), see §12.
 *
 * <p><b>Debounce</b> (§4): at most one push per {@code (shopId, type, id)} per window (500 ms).
 * The first event goes out at once; repeats inside the window are merged into one trailing push
 * at the end of the window, so the browser always refetches after the last change.
 */
@Slf4j
@Component
public class ShopSessionRegistry {

    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    private final Map<String, Set<RealtimeSession>> byShop = new ConcurrentHashMap<>();
    private final Map<DebounceKey, Instant> lastSent = new ConcurrentHashMap<>();
    private final Set<DebounceKey> trailingPending = ConcurrentHashMap.newKeySet();
    private final ScheduledExecutorService trailing;
    private final Clock clock;
    private final Duration debounceWindow;
    private final int maxPerUser;
    private final int maxPerShop;

    @Autowired
    public ShopSessionRegistry(Clock clock) {
        this(clock, RealtimeProperties.DEFAULT_DEBOUNCE_WINDOW, RealtimeProperties.DEFAULT_MAX_SESSIONS_PER_USER,
                RealtimeProperties.DEFAULT_MAX_SESSIONS_PER_SHOP);
    }

    /** For unit tests: custom window and limits. */
    ShopSessionRegistry(Clock clock, Duration debounceWindow, int maxPerUser, int maxPerShop) {
        this.clock = clock;
        this.debounceWindow = debounceWindow;
        this.maxPerUser = maxPerUser;
        this.maxPerShop = maxPerShop;
        this.trailing = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "realtime-debounce");
            t.setDaemon(true);
            return t;
        });
    }

    @PreDestroy
    void shutdown() {
        trailing.shutdownNow();
    }

    private record DebounceKey(String shopId, String type, String entityId) {
    }

    // ==== Membership =====================================================================

    /**
     * Adds a session to its shop's group. When the user already has {@code maxPerUser} sockets or
     * the shop {@code maxPerShop}, the oldest ones are closed first ({@code 4409}).
     */
    public void register(RealtimeSession session) {
        Set<RealtimeSession> group = byShop.computeIfAbsent(session.shopId(), k -> ConcurrentHashMap.newKeySet());
        List<RealtimeSession> toClose = new ArrayList<>();
        synchronized (group) {
            List<RealtimeSession> sameUser = group.stream()
                    .filter(s -> s.userId().equals(session.userId()))
                    .sorted(Comparator.comparing(RealtimeSession::connectedAt))
                    .toList();
            for (int i = 0; i <= sameUser.size() - maxPerUser; i++) {
                toClose.add(sameUser.get(i));
            }
            toClose.forEach(group::remove);
            List<RealtimeSession> all = group.stream().sorted(Comparator.comparing(RealtimeSession::connectedAt)).toList();
            for (int i = 0; i <= all.size() - maxPerShop; i++) {
                toClose.add(all.get(i));
                group.remove(all.get(i));
            }
            group.add(session);
        }
        toClose.forEach(s -> s.close(RealtimeCloseCodes.TOO_MANY_SESSIONS));
    }

    public void remove(RealtimeSession session) {
        byShop.computeIfPresent(session.shopId(), (k, group) -> {
            group.remove(session);
            return group.isEmpty() ? null : group;
        });
    }

    /** Snapshot of every registered session (sweeper). */
    public List<RealtimeSession> all() {
        return byShop.values().stream().flatMap(Set::stream).toList();
    }

    public int size() {
        return byShop.values().stream().mapToInt(Set::size).sum();
    }

    // ==== Push ===========================================================================

    /** Pushes an event to the eligible sessions of its shop, debounced. Never throws. */
    public void send(RealtimeEvent event) {
        if (event == null || event.shopId() == null || event.type() == null) {
            return;
        }
        DebounceKey key = new DebounceKey(event.shopId(), event.type().name(), event.entityId());
        Instant now = clock.instant();
        Instant previous = lastSent.get(key);
        if (previous != null && now.isBefore(previous.plus(debounceWindow))) {
            if (trailingPending.add(key)) {
                long delay = Math.max(1, Duration.between(now, previous.plus(debounceWindow)).toMillis());
                trailing.schedule(() -> {
                    trailingPending.remove(key);
                    lastSent.put(key, clock.instant());
                    deliver(event);
                }, delay, TimeUnit.MILLISECONDS);
            }
            return;
        }
        lastSent.put(key, now);
        deliver(event);
    }

    /** Pushes to the shop's sessions that hold the required permission. Package-private for tests. */
    int deliver(RealtimeEvent event) {
        Set<RealtimeSession> group = byShop.get(event.shopId());
        if (group == null || group.isEmpty()) {
            return 0;
        }
        String json = payload(event, clock.instant());
        int delivered = 0;
        for (RealtimeSession session : List.copyOf(group)) {
            if (!Objects.equals(session.shopId(), event.shopId())) {
                continue; // defence in depth: never cross shops
            }
            if (event.requiredPermission() != null && !session.permissions().contains(event.requiredPermission())) {
                continue;
            }
            if (session.sendText(json)) {
                delivered++;
            } else {
                remove(session);
            }
        }
        return delivered;
    }

    /** Drops debounce entries older than the window (called by the sweeper). */
    public void pruneDebounce() {
        Instant cutoff = clock.instant().minus(debounceWindow.multipliedBy(2));
        lastSent.entrySet().removeIf(e -> e.getValue().isBefore(cutoff));
    }

    /** {@code {"type":"ORDER_CHANGED","id":"...","at":"..."}}: ids and type only, no personal data (§4). */
    static String payload(RealtimeEvent event, Instant at) {
        String id = event.entityId() != null && SAFE_ID.matcher(event.entityId()).matches()
                ? "\"" + event.entityId() + "\"" : "null";
        return "{\"type\":\"" + event.type().name() + "\",\"id\":" + id + ",\"at\":\"" + at + "\"}";
    }
}
