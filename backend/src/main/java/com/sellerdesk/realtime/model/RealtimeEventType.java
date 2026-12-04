package com.sellerdesk.realtime.model;

import com.sellerdesk.common.security.Permission;
import java.util.Optional;

/**
 * Live WebSocket signal types ({@code docs/modules/REALTIME.md §2}).
 */
public enum RealtimeEventType {
    ORDER_CHANGED(Permission.ORDER_VIEW),
    SHIPMENT_CHANGED(Permission.ORDER_VIEW),
    RETURN_CHANGED(Permission.RETURN_VIEW),
    STOCK_CHANGED(Permission.STOCK_VIEW),
    NOTIFICATION_CREATED(null);

    private final Permission defaultPermission;

    RealtimeEventType(Permission defaultPermission) {
        this.defaultPermission = defaultPermission;
    }

    public Optional<Permission> defaultPermission() {
        return Optional.ofNullable(defaultPermission);
    }
}
