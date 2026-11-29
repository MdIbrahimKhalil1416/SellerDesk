package com.sellerdesk.common.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Turns on {@code @Scheduled} background jobs, e.g. {@code ImageCleanupJob}.
 *
 * <p>Remember: scheduled jobs run outside any HTTP request, so there is no logged-in user and
 * no TenantContext. A job must pass {@code shopId} explicitly, or run each shop inside
 * {@code SystemActorScope} (docs/modules/NOTIFICATIONS.md §4).
 *
 * <p>{@code sellerdesk.scheduling.enabled=false} turns every {@code @Scheduled} method off (the
 * test profile does this; tests call job methods directly). Each job also has its own
 * {@code jobs-enabled} switch.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "sellerdesk.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class SchedulingConfig {
}
