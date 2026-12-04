package com.sellerdesk.common.config;

import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Turns on {@code @Async}: such methods run on a background thread pool (Spring Boot's
 * {@code applicationTaskExecutor}) and the caller does not wait for them.
 *
 * <p>Used for sending email, so a slow or failing mail server never slows down or breaks an
 * HTTP request. Like scheduled jobs, async code has no TenantContext and no logged-in user:
 * pass everything it needs as parameters.
 */
@Configuration
@EnableAsync
public class AsyncConfig {

    /**
     * Bounded async executor for audit log writes (docs/modules/AUDIT.md §4, §12).
     * Uses {@link ThreadPoolExecutor.AbortPolicy} (never CallerRunsPolicy) so full queue drops
     * the audit entry rather than slowing the HTTP request.
     */
    @Bean(name = "auditExecutor")
    public Executor auditExecutor(AppProperties properties) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(properties.audit().queueCapacity());
        executor.setThreadNamePrefix("audit-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.initialize();
        return executor;
    }

    /**
     * Bounded async executor for WebSocket broadcasts (docs/modules/REALTIME.md §4, §6).
     * Drops via {@link ThreadPoolExecutor.AbortPolicy} instead of blocking callers when queue (1000) fills.
     */
    @Bean(name = "realtimeExecutor")
    public Executor realtimeExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(1_000);
        executor.setThreadNamePrefix("realtime-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.initialize();
        return executor;
    }
}
