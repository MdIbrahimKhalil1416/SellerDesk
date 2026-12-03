package com.sellerdesk.subscription.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.sellerdesk.common.security.TenantContext;
import com.sellerdesk.subscription.config.SubscriptionProperties;
import com.sellerdesk.subscription.model.LimitType;
import com.sellerdesk.subscription.model.Plan;
import com.sellerdesk.subscription.model.Subscription;
import com.sellerdesk.subscription.model.SubscriptionStatus;
import com.sellerdesk.subscription.model.SubscriptionUsage;
import com.sellerdesk.subscription.repository.SubscriptionQueryRepository;
import com.sellerdesk.subscription.repository.SubscriptionRepository;
import com.sellerdesk.subscription.repository.SubscriptionUsageRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class PlanLimitGuardTest {

    private static final String SHOP = "650000000000000000000001";
    // 2026-11-30 23:59 Asia/Dhaka = 2026-11-30T17:59:00Z
    private static final Instant DHAKA_NOV_END = Instant.parse("2026-11-30T17:59:00Z");
    // 2026-12-01 00:00 Asia/Dhaka = 2026-11-30T18:00:00Z
    private static final Instant DHAKA_DEC_START = Instant.parse("2026-11-30T18:00:00Z");

    private final SubscriptionProperties properties = SubscriptionProperties.defaults();
    private final SubscriptionRepository subscriptionRepository = mock(SubscriptionRepository.class);
    private final SubscriptionUsageRepository usageRepository = mock(SubscriptionUsageRepository.class);
    private final SubscriptionQueryRepository queryRepository = mock(SubscriptionQueryRepository.class);

    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }

    private PlanLimitGuard guardAt(Instant instant) {
        return new PlanLimitGuard(properties, subscriptionRepository, usageRepository, queryRepository,
                Clock.fixed(instant, ZoneOffset.UTC));
    }

    private static Subscription sub(Plan plan) {
        Subscription s = new Subscription();
        s.setId("sub1");
        s.setShopId(SHOP);
        s.setPlan(plan);
        s.setStatus(SubscriptionStatus.ACTIVE);
        return s;
    }

    @Test
    void activeProductsCheckBelowAtAndAboveLimit() {
        TenantContext.setShopId(SHOP);
        when(subscriptionRepository.findByShopId(SHOP)).thenReturn(Optional.of(sub(Plan.FREE)));
        PlanLimitGuard guard = guardAt(DHAKA_DEC_START);

        when(queryRepository.countActiveProducts(SHOP)).thenReturn(29);
        guard.check(LimitType.ACTIVE_PRODUCTS);

        when(queryRepository.countActiveProducts(SHOP)).thenReturn(30);
        assertThatThrownBy(() -> guard.check(LimitType.ACTIVE_PRODUCTS))
                .isInstanceOf(PlanLimitExceededException.class)
                .satisfies(ex -> {
                    PlanLimitExceededException p = (PlanLimitExceededException) ex;
                    assertThat(p.getStatus().value()).isEqualTo(402);
                    assertThat(p.getDetails()).containsEntry("limitType", "ACTIVE_PRODUCTS")
                            .containsEntry("limit", 30)
                            .containsEntry("used", 30)
                            .containsEntry("plan", "FREE");
                });

        // After downgrade from STARTER (45 products on FREE 30): blocked at 45, allowed once archived down to 29.
        when(queryRepository.countActiveProducts(SHOP)).thenReturn(45);
        assertThatThrownBy(() -> guard.check(LimitType.ACTIVE_PRODUCTS))
                .isInstanceOf(PlanLimitExceededException.class);
        when(queryRepository.countActiveProducts(SHOP)).thenReturn(29);
        guard.check(LimitType.ACTIVE_PRODUCTS);
    }

    @Test
    void staffUsersCheckAllowsBelowAndRejectsAtLimit() {
        TenantContext.setShopId(SHOP);
        when(subscriptionRepository.findByShopId(SHOP)).thenReturn(Optional.of(sub(Plan.FREE)));
        PlanLimitGuard guard = guardAt(DHAKA_DEC_START);

        when(queryRepository.countStaffUsers(SHOP, DHAKA_DEC_START)).thenReturn(0);
        guard.check(LimitType.STAFF_USERS);

        when(queryRepository.countStaffUsers(SHOP, DHAKA_DEC_START)).thenReturn(1);
        assertThatThrownBy(() -> guard.check(LimitType.STAFF_USERS))
                .isInstanceOf(PlanLimitExceededException.class);
    }

    @Test
    void unlimitedPlanAllowsAndStillIncrementsOrderUsage() {
        TenantContext.setShopId(SHOP);
        when(subscriptionRepository.findByShopId(SHOP)).thenReturn(Optional.of(sub(Plan.PRO)));
        PlanLimitGuard guard = guardAt(DHAKA_DEC_START);

        guard.check(LimitType.ACTIVE_PRODUCTS);
        verify(queryRepository, never()).countActiveProducts(any());

        SubscriptionUsage usage = new SubscriptionUsage();
        usage.setOrdersCreated(500);
        when(queryRepository.incrementOrderUsageIfBelow(SHOP, "2026-12", -1)).thenReturn(Optional.of(usage));
        guard.consumeOrder();
        verify(queryRepository).incrementOrderUsageIfBelow(SHOP, "2026-12", -1);
    }

    @Test
    void dhakaMonthBoundaryResetsOrderCounter() {
        TenantContext.setShopId(SHOP);
        when(subscriptionRepository.findByShopId(SHOP)).thenReturn(Optional.of(sub(Plan.FREE)));

        when(queryRepository.incrementOrderUsageIfBelow(SHOP, "2026-11", 100)).thenReturn(Optional.empty());
        SubscriptionUsage novFull = new SubscriptionUsage();
        novFull.setOrdersCreated(100);
        when(usageRepository.findByShopIdAndPeriod(SHOP, "2026-11")).thenReturn(Optional.of(novFull));

        assertThatThrownBy(() -> guardAt(DHAKA_NOV_END).consumeOrder())
                .isInstanceOf(PlanLimitExceededException.class);

        SubscriptionUsage decFirst = new SubscriptionUsage();
        decFirst.setOrdersCreated(1);
        when(usageRepository.findByShopIdAndPeriod(SHOP, "2026-12")).thenReturn(Optional.empty());
        when(queryRepository.incrementOrderUsageIfBelow(SHOP, "2026-12", 100)).thenReturn(Optional.of(decFirst));

        PlanLimitGuard decGuard = guardAt(DHAKA_DEC_START);
        decGuard.prepareOrderSlot();
        decGuard.consumeOrder();
        verify(queryRepository).ensureUsageDocument(eq(SHOP), eq("2026-12"), any(Instant.class));
        verify(queryRepository).incrementOrderUsageIfBelow(SHOP, "2026-12", 100);
    }

    @Test
    void missingSubscriptionFallsBackToDefaultPlan() {
        TenantContext.setShopId(SHOP);
        when(subscriptionRepository.findByShopId(SHOP)).thenReturn(Optional.empty());
        when(subscriptionRepository.insert(any(Subscription.class))).thenAnswer(inv -> inv.getArgument(0));
        when(queryRepository.countActiveProducts(SHOP)).thenReturn(0);

        guardAt(DHAKA_DEC_START).check(LimitType.ACTIVE_PRODUCTS);
        verify(subscriptionRepository).insert(any(Subscription.class));
    }
}
