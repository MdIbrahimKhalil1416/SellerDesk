package com.sellerdesk.realtime.service;

import org.springframework.web.socket.CloseStatus;

/**
 * Application close codes of {@code /ws/events} (docs/modules/REALTIME.md §3, §5).
 *
 * <ul>
 *   <li>{@code 4000 RENEW}: max session age reached; the client gets a new ticket and reconnects at once.</li>
 *   <li>{@code 4401 UNAUTHORIZED}: ticket missing / expired / reused, user disabled, token revoked.
 *       The client does not reconnect; the normal REST flow handles auth (refresh or logout).</li>
 *   <li>{@code 4403 SHOP_SUSPENDED} / forbidden: the shop is suspended or the user has no shop.</li>
 *   <li>{@code 4409 TOO_MANY_SESSIONS}: closed because the user or shop opened too many sockets.</li>
 * </ul>
 */
public final class RealtimeCloseCodes {

    public static final CloseStatus RENEW = new CloseStatus(4000, "RENEW");
    public static final CloseStatus UNAUTHORIZED = new CloseStatus(4401, "UNAUTHORIZED");
    public static final CloseStatus SHOP_SUSPENDED = new CloseStatus(4403, "SHOP_SUSPENDED");
    public static final CloseStatus FORBIDDEN = new CloseStatus(4403, "FORBIDDEN");
    public static final CloseStatus TOO_MANY_SESSIONS = new CloseStatus(4409, "TOO_MANY_SESSIONS");

    private RealtimeCloseCodes() {
    }
}
