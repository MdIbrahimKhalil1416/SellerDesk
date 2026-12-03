package com.sellerdesk.subscription.service;

import com.sellerdesk.common.security.SystemActor;
import com.sellerdesk.common.security.SystemActorScope;
import com.sellerdesk.common.security.TenantContext;
import com.sellerdesk.subscription.config.SubscriptionProperties;
import com.sellerdesk.subscription.repository.SubscriptionQueryRepository;
import com.sellerdesk.subscription.repository.SubscriptionQueryRepository.ExpiredStub;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Daily expiry sweep for paid subscriptions (docs/modules/SUBSCRIPTION.md §6.4).
 *
 * <p>Iterates shop-by-shop inside {@link SystemActorScope} and isolates per-shop failures so one
 * bad document never halts other shops or leaks {@link TenantContext}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SubscriptionJobs {

    private final SubscriptionQueryRepository queryRepository;
    private final SubscriptionService subscriptionService;
    private final SubscriptionProperties properties;
    private final Clock clock;

    @Value("${sellerdesk.scheduling.enabled:true}")
    private boolean schedulingEnabled = true;

    @Scheduled(cron = "${sellerdesk.subscription.expiry-cron:0 10 0 * * *}", zone = "Asia/Dhaka")
    public void expirePaidPlans() {
        if (!schedulingEnabled || !properties.jobsEnabled()) {
            return;
        }
        runExpirySweep();
    }

    public void runExpirySweep() {
        assertTenantContextEmpty();
        List<ExpiredStub> due = queryRepository.findExpiredPaidStubs(Instant.now(clock));
        if (due.isEmpty()) {
            return;
        }
        SystemActor system = SystemActor.system();
        int expiredCount = 0;
        for (ExpiredStub stub : due) {
            try {
                Object updated = SystemActorScope.runAs(stub.shopId(), system,
                        () -> subscriptionService.expire(stub.id()));
                if (updated != null) {
                    expiredCount++;
                }
            } catch (RuntimeException e) {
                log.error("Failed to expire subscription {} for shop {}: {}",
                        stub.id(), stub.shopId(), e.getMessage(), e);
            }
        }
        assertTenantContextEmpty();
        log.info("Subscription expiry sweep checked {} due rows, expired {}", due.size(), expiredCount);
    }

    private static void assertTenantContextEmpty() {
        if (TenantContext.getShopId() != null) {
            throw new IllegalStateException("TenantContext leaked outside scheduled subscription sweep");
        }
    }
}
