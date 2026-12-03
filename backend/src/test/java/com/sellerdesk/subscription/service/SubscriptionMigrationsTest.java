package com.sellerdesk.subscription.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.sellerdesk.subscription.config.SubscriptionProperties;
import com.sellerdesk.subscription.model.Subscription;
import com.sellerdesk.subscription.repository.SubscriptionQueryRepository;
import com.sellerdesk.subscription.repository.SubscriptionRepository;
import com.sellerdesk.subscription.repository.SubscriptionUsageRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

class SubscriptionMigrationsTest {

    @Test
    void migrationIsIdempotentEvenWhenDuplicateKeyRaceOccurs() {
        SubscriptionQueryRepository queryRepo = mock(SubscriptionQueryRepository.class);
        SubscriptionRepository subRepo = mock(SubscriptionRepository.class);
        Clock clock = Clock.fixed(Instant.parse("2026-12-03T10:00:00Z"), ZoneOffset.UTC);
        PlanLimitGuard guard = new PlanLimitGuard(
                SubscriptionProperties.defaults(), subRepo, mock(SubscriptionUsageRepository.class), queryRepo, clock);
        SubscriptionMigrations migrations = new SubscriptionMigrations(queryRepo, subRepo, guard, clock);

        when(queryRepo.findShopIdsWithoutSubscription())
                .thenReturn(List.of("shop1", "shop2"))
                .thenReturn(List.of());
        when(subRepo.insert(any(Subscription.class)))
                .thenAnswer(inv -> inv.getArgument(0))
                .thenThrow(new DuplicateKeyException("already inserted"));

        int first = migrations.migrateExistingShops();
        int second = migrations.migrateExistingShops();

        assertThat(first).isEqualTo(1);
        assertThat(second).isZero();
        verify(subRepo, times(2)).insert(any(Subscription.class));
    }
}
