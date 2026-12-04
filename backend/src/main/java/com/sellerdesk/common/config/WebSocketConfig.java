package com.sellerdesk.common.config;

import com.sellerdesk.realtime.service.OriginCheckInterceptor;
import com.sellerdesk.realtime.service.RealtimeWebSocketHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/**
 * Registers the live-updates socket {@code /ws/events} (docs/modules/REALTIME.md §3, §7).
 *
 * <p>Plain WebSocket, no STOMP: the client cannot subscribe to anything; the server decides the
 * shop group at auth time. Same port and origin as the REST API, so Render and Docker need no
 * extra settings.
 *
 * <p>{@code setAllowedOrigins("*")} only switches off Spring's built-in same-origin check (the
 * Vite dev proxy would fail it); {@link OriginCheckInterceptor} does the real check against
 * {@code sellerdesk.realtime.allowed-origins}.
 */
@Configuration
@EnableWebSocket
@RequiredArgsConstructor
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(name = "sellerdesk.realtime.enabled", havingValue = "true", matchIfMissing = true)
public class WebSocketConfig implements WebSocketConfigurer {

    public static final String EVENTS_PATH = "/ws/events";

    private final RealtimeWebSocketHandler handler;
    private final OriginCheckInterceptor originCheck;

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(handler, EVENTS_PATH)
                .addInterceptors(originCheck)
                .setAllowedOrigins("*");
    }
}
