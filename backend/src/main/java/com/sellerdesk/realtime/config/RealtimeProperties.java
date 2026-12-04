package com.sellerdesk.realtime.config;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * WebSocket realtime settings ({@code docs/modules/REALTIME.md §9}).
 *
 * @param enabled         kills both the ticket endpoint (404) and WebSocket registration when false
 * @param allowedOrigins  origins allowed to open {@code /ws/events}
 * @param ticketTtl       one-time ticket lifetime (default 30s)
 * @param authTimeout     grace window for the first {@code auth} message after connect (default 5s)
 * @param pingInterval    server keepalive ping interval (default 25s)
 * @param maxSessionAge   max connection lifetime before closing with {@code 4000 RENEW} (default 15m)
 */
@ConfigurationProperties(prefix = "sellerdesk.realtime")
public record RealtimeProperties(
        @DefaultValue("true") boolean enabled,
        List<String> allowedOrigins,
        @DefaultValue("PT30S") Duration ticketTtl,
        @DefaultValue("PT5S") Duration authTimeout,
        @DefaultValue("PT25S") Duration pingInterval,
        @DefaultValue("PT15M") Duration maxSessionAge) {

    public static final Duration DEFAULT_PONG_TIMEOUT = Duration.ofSeconds(60);
    public static final Duration DEFAULT_DEBOUNCE_WINDOW = Duration.ofMillis(500);
    public static final int DEFAULT_MAX_SESSIONS_PER_USER = 5;
    public static final int DEFAULT_MAX_SESSIONS_PER_SHOP = 200;

    public List<String> normalizedAllowedOrigins() {
        if (allowedOrigins == null || allowedOrigins.isEmpty()) {
            return List.of();
        }
        return allowedOrigins.stream()
                .filter(s -> s != null && !s.isBlank())
                .flatMap(s -> List.of(s.split(",")).stream())
                .map(RealtimeProperties::normalizeOrigin)
                .filter(s -> !s.isEmpty())
                .distinct()
                .toList();
    }

    public static String normalizeOrigin(String origin) {
        if (origin == null) {
            return "";
        }
        String trimmed = origin.trim().toLowerCase(Locale.ROOT);
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }
}
