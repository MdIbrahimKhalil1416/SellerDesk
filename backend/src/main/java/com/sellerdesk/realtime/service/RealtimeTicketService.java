package com.sellerdesk.realtime.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.sellerdesk.common.config.CacheConfig;
import com.sellerdesk.common.security.AppUserDetails;
import com.sellerdesk.common.security.CurrentUser;
import com.sellerdesk.common.security.Permission;
import com.sellerdesk.common.security.Role;
import com.sellerdesk.realtime.config.RealtimeProperties;
import com.sellerdesk.realtime.dto.TicketResponse;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

/**
 * Issues and atomically consumes short-lived one-time WebSocket handshake tickets
 * ({@code docs/modules/REALTIME.md §3}). Never logs ticket strings.
 */
@Service
public class RealtimeTicketService {

    private static final int TICKET_BYTES = 32;
    private static final Base64.Encoder BASE64_URL = Base64.getUrlEncoder().withoutPadding();

    /** Server-side ticket snapshot bound strictly to the authenticated user's shopId. */
    public record TicketEntry(
            String userId,
            String shopId,
            Role role,
            Set<Permission> permissions,
            int tokenVersion) {
    }

    private final Cache<Object, Object> tickets;
    private final CurrentUser currentUser;
    private final RealtimeProperties properties;
    private final SecureRandom random = new SecureRandom();

    @Autowired
    public RealtimeTicketService(CacheManager cacheManager, CurrentUser currentUser, RealtimeProperties properties) {
        this(nativeCache(cacheManager), currentUser, properties);
    }

    /** Constructor for fast unit tests with a custom ticker-backed Caffeine cache. */
    RealtimeTicketService(Cache<Object, Object> tickets, CurrentUser currentUser, RealtimeProperties properties) {
        this.tickets = tickets;
        this.currentUser = currentUser;
        this.properties = properties;
    }

    private static Cache<Object, Object> nativeCache(CacheManager cacheManager) {
        org.springframework.cache.Cache springCache = cacheManager.getCache(CacheConfig.REALTIME_TICKETS);
        if (springCache instanceof CaffeineCache caffeineCache) {
            return caffeineCache.getNativeCache();
        }
        throw new IllegalStateException("Missing Caffeine cache " + CacheConfig.REALTIME_TICKETS);
    }

    /**
     * Generates a single-use 32-byte random ticket bound to the caller's JWT identity and shopId.
     *
     * @throws AccessDeniedException if caller is {@code PLATFORM_ADMIN} or has no {@code shopId}
     */
    public TicketResponse issueTicket() {
        AppUserDetails user = currentUser.details();
        if (user.role() == Role.PLATFORM_ADMIN || user.shopId() == null) {
            throw new AccessDeniedException("Only shop users can open realtime connections");
        }
        // Also validates TenantContext consistency.
        String shopId = currentUser.shopId();
        byte[] bytes = new byte[TICKET_BYTES];
        random.nextBytes(bytes);
        String ticket = BASE64_URL.encodeToString(bytes);

        TicketEntry entry = new TicketEntry(
                user.userId(),
                shopId,
                user.role(),
                user.permissions(),
                user.tokenVersion());
        tickets.put(ticket, entry);
        return new TicketResponse(ticket, properties.ticketTtl().toSeconds());
    }

    /** Atomically removes and returns the ticket entry, enforcing single-use semantics. */
    public Optional<TicketEntry> consume(String ticket) {
        if (ticket == null || ticket.isBlank()) {
            return Optional.empty();
        }
        Object entry = tickets.asMap().remove(ticket);
        return entry instanceof TicketEntry t ? Optional.of(t) : Optional.empty();
    }
}
