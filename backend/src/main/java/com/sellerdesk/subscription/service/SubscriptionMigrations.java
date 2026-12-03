package com.sellerdesk.subscription.service;

import com.sellerdesk.common.security.SystemActor;
import com.sellerdesk.subscription.model.Subscription;
import com.sellerdesk.subscription.repository.SubscriptionQueryRepository;
import com.sellerdesk.subscription.repository.SubscriptionRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

/**
 * Idempotently provisions the configured default subscription plan for any existing shop that
 * does not have one yet (docs/modules/SUBSCRIPTION.md §6.6). Safe to run on every startup.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SubscriptionMigrations implements ApplicationRunner {

    private final SubscriptionQueryRepository queryRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final PlanLimitGuard planLimitGuard;
    private final Clock clock;

    @Override
    public void run(ApplicationArguments args) {
        try {
            migrateExistingShops();
        } catch (RuntimeException e) {
            // Never block startup or context-only WebMvc/@SpringBootTest tests without MongoDB.
            log.warn("Subscription startup migration skipped/failed: {}", e.toString());
        }
    }

    public int migrateExistingShops() {
        List<String> missing = queryRepository.findShopIdsWithoutSubscription();
        if (missing.isEmpty()) {
            return 0;
        }
        SystemActor system = SystemActor.system();
        Instant now = Instant.now(clock);
        int inserted = 0;
        for (String shopId : missing) {
            Subscription sub = planLimitGuard.buildDefaultSubscription(shopId, system.userId(), system.name(), now);
            try {
                subscriptionRepository.insert(sub);
                inserted++;
            } catch (DuplicateKeyException ignored) {
                // Another instance created this shop's subscription concurrently.
            } catch (RuntimeException e) {
                log.warn("Failed to backfill default subscription for shop {}: {}", shopId, e.getMessage());
            }
        }
        if (inserted > 0) {
            log.info("Provisioned default subscription plan for {} existing shop(s)", inserted);
        }
        return inserted;
    }
}
