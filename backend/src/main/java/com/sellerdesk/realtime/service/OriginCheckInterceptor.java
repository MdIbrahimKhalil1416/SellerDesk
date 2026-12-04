package com.sellerdesk.realtime.service;

import com.sellerdesk.realtime.config.RealtimeProperties;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

/**
 * Validates the HTTP {@code Origin} header on the WebSocket upgrade handshake against
 * {@code sellerdesk.realtime.allowed-origins}. Rejects mismatches with {@code 403 Forbidden}.
 */
@Component
@RequiredArgsConstructor
public class OriginCheckInterceptor implements HandshakeInterceptor {

    private final RealtimeProperties properties;

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler wsHandler,
                                   Map<String, Object> attributes) {
        String normalizedOrigin = RealtimeProperties.normalizeOrigin(request.getHeaders().getOrigin());
        List<String> allowed = properties.normalizedAllowedOrigins();
        if (normalizedOrigin.isEmpty() || !allowed.contains(normalizedOrigin)) {
            response.setStatusCode(HttpStatus.FORBIDDEN);
            return false;
        }
        return true;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler wsHandler,
                               Exception exception) {
        // Nothing to clean up.
    }
}
