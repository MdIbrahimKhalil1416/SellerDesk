package com.sellerdesk.realtime.service;

import com.sellerdesk.realtime.config.RealtimeProperties;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;

/**
 * Keeps sockets honest (docs/modules/REALTIME.md §5).
 *
 * <ul>
 *   <li>{@link #ping()} every 25 s: a ping frame keeps proxies from closing idle sockets; a session
 *       with no pong for 60 s is closed. Sessions older than 15 min are closed with {@code 4000 RENEW}.</li>
 *   <li>{@link #sweep()} every 60 s: re-checks user and shop of every session (logout, role change,
 *       staff disabled → {@code 4401}; shop suspended → {@code 4403}).</li>
 * </ul>
 * Both are public so tests can trigger them (scheduling is off in tests).
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "sellerdesk.realtime.enabled", havingValue = "true", matchIfMissing = true)
public class RealtimeSessionSweeper {

    private final ShopSessionRegistry registry;
    private final RealtimeAccessCheck accessCheck;
    private final RealtimeProperties properties;
    private final Clock clock;

    @Scheduled(fixedDelayString = "${sellerdesk.realtime.ping-interval:PT25S}",
            initialDelayString = "${sellerdesk.realtime.ping-interval:PT25S}")
    public void ping() {
        Instant now = clock.instant();
        for (RealtimeSession s : registry.all()) {
            if (s.connectedAt().plus(properties.maxSessionAge()).isBefore(now)) {
                close(s, RealtimeCloseCodes.RENEW);
            } else if (s.lastPongAt().plus(RealtimeProperties.DEFAULT_PONG_TIMEOUT).isBefore(now)) {
                close(s, CloseStatus.SESSION_NOT_RELIABLE);
            } else if (!s.ping()) {
                registry.remove(s);
            }
        }
        registry.pruneDebounce();
    }

    @Scheduled(fixedDelayString = "PT60S", initialDelayString = "PT60S")
    public void sweep() {
        for (RealtimeSession s : registry.all()) {
            try {
                Optional<CloseStatus> denied = accessCheck.check(s.userId(), s.shopId(), s.tokenVersion());
                denied.ifPresent(status -> close(s, status));
            } catch (RuntimeException e) {
                log.warn("Realtime sweep failed for session {}: {}", s.id(), e.getMessage());
            }
        }
    }

    private void close(RealtimeSession s, CloseStatus status) {
        registry.remove(s);
        s.close(status);
    }
}
