package com.sellerdesk.common.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import org.springframework.boot.cache.autoconfigure.CacheManagerCustomizer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Turns on Spring's {@code @Cacheable} support. The cache itself is Caffeine (in-memory).
 *
 * <p>Default settings for every cache come from application.yml ({@code spring.cache.caffeine.spec}).
 * Caches that need other settings are registered here with their own spec.
 */
@Configuration
@EnableCaching
public class CacheConfig {

    /**
     * Active products per shop for the order form (docs/modules/PRODUCT.md §7). Every product
     * change evicts the shop's entry, so the 10 minutes are only a safety net.
     */
    public static final String PRODUCT_LOOKUP = "productLookup";

    /**
     * Permission list and role defaults for the staff screen (docs/modules/STAFF.md §3.2). Built
     * from enums, so it only changes with a deploy: no expiry.
     */
    public static final String STAFF_PERMISSION_CATALOG = "staffPermissionCatalog";

    /**
     * Settings per shop (delivery charges, low-stock default, order number prefix), read by other
     * modules on hot paths ({@code ShopSettingsLookup}). Every settings change evicts the shop's
     * entry, so the 10 minutes are only a safety net.
     */
    public static final String SHOP_SETTINGS = "shopSettings";

    /** Analytics responses per shop + metric + range (docs/modules/ANALYTICS.md §4). */
    public static final String ANALYTICS = "analytics";
    public static final Duration ANALYTICS_TTL = Duration.ofMinutes(2);

    /**
     * Profit responses per shop + cache generation + endpoint + range (docs/modules/PROFIT.md §6.3).
     * An expense write bumps the shop's generation, so its old entries are never read again.
     */
    public static final String PROFIT = "profit";
    public static final Duration PROFIT_TTL = Duration.ofMinutes(2);

    /** Shop status for suspended-shop checks in JwtAuthenticationFilter (docs/modules/PLATFORM.md §4). */
    public static final String SHOP_STATUS = "shopStatus";
    public static final Duration SHOP_STATUS_TTL = Duration.ofSeconds(30);

    /** Platform-wide aggregate statistics (docs/modules/PLATFORM.md §6). */
    public static final String PLATFORM_STATS = "platformStats";
    public static final Duration PLATFORM_STATS_TTL = Duration.ofMinutes(5);

    /** Single-use WebSocket handshake tickets (docs/modules/REALTIME.md §3). */
    public static final String REALTIME_TICKETS = "realtimeTickets";
    public static final Duration REALTIME_TICKETS_TTL = Duration.ofSeconds(30);

    @Bean
    CacheManagerCustomizer<CaffeineCacheManager> perCacheSettings() {
        return cacheManager -> {
            cacheManager.registerCustomCache(SHOP_SETTINGS, Caffeine.newBuilder()
                    .expireAfterWrite(Duration.ofMinutes(10))
                    .maximumSize(10_000)
                    .build());
            cacheManager.registerCustomCache(PRODUCT_LOOKUP, Caffeine.newBuilder()
                    .expireAfterWrite(Duration.ofMinutes(10))
                    .maximumSize(1000)
                    .build());
            // Time-based only: no eviction on writes; analytics may be up to 2 minutes behind.
            cacheManager.registerCustomCache(ANALYTICS, Caffeine.newBuilder()
                    .expireAfterWrite(ANALYTICS_TTL)
                    .maximumSize(5_000)
                    .build());
            cacheManager.registerCustomCache(PROFIT, Caffeine.newBuilder()
                    .expireAfterWrite(PROFIT_TTL)
                    .maximumSize(5_000)
                    .build());
            cacheManager.registerCustomCache(STAFF_PERMISSION_CATALOG, Caffeine.newBuilder()
                    .maximumSize(1)
                    .build());
            cacheManager.registerCustomCache(SHOP_STATUS, Caffeine.newBuilder()
                    .expireAfterWrite(SHOP_STATUS_TTL)
                    .maximumSize(10_000)
                    .build());
            cacheManager.registerCustomCache(PLATFORM_STATS, Caffeine.newBuilder()
                    .expireAfterWrite(PLATFORM_STATS_TTL)
                    .maximumSize(5)
                    .build());
            cacheManager.registerCustomCache(REALTIME_TICKETS, Caffeine.newBuilder()
                    .expireAfterWrite(REALTIME_TICKETS_TTL)
                    .maximumSize(10_000)
                    .build());
        };
    }
}
