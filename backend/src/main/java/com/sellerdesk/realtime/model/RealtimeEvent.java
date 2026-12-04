package com.sellerdesk.realtime.model;

import com.sellerdesk.common.security.Permission;
import jakarta.annotation.Nullable;

/**
 * Internal Spring application event delivered after commit and pushed over WebSocket to the
 * owning shop's eligible sessions.
 */
public record RealtimeEvent(
        String shopId,
        RealtimeEventType type,
        @Nullable String entityId,
        @Nullable Permission requiredPermission) {

    public RealtimeEvent(String shopId, RealtimeEventType type, @Nullable String entityId) {
        this(shopId, type, entityId, type.defaultPermission().orElse(null));
    }
}
