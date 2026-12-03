package com.sellerdesk.subscription.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.sellerdesk.common.security.CurrentUser;
import com.sellerdesk.common.security.SystemActorScope;
import com.sellerdesk.common.security.TenantContext;
import com.sellerdesk.subscription.config.SubscriptionProperties;
import com.sellerdesk.subscription.model.Plan;
import com.sellerdesk.subscription.model.Subscription;
import com.sellerdesk.subscription.model.SubscriptionStatus;
import com.sellerdesk.subscription.repository.PlanRequestRepository;
import com.sellerdesk.subscription.repository.SubscriptionQueryRepository;
import com.sellerdesk.subscription.repository.SubscriptionQueryRepository.ExpiredStub;
import com.sellerdesk.subscription.repository.SubscriptionRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class SubscriptionJobsTest {

    private static final Instant NOW = Instant.parse("2026-12-03T18:10:00Z");

    private final SubscriptionQueryRepository queryRepository = mock(SubscriptionQueryRepository.class);
    private final SubscriptionRepository subscriptionRepository = mock(SubscriptionRepository.class);
    private final PlanRequestRepository planRequestRepository = mock(PlanRequestRepository.class);
    private final PlanLimitGuard planLimitGuard = mock(PlanLimitGuard.class);
    private final SubscriptionProperties props = SubscriptionProperties.defaults();
    private final SubscriptionService service = new SubscriptionService(
            props, subscriptionRepository, planRequestRepository, planLimitGuard,
            new MockPaymentGateway(props), mock(CurrentUser.class), Clock.fixed(NOW, ZoneOffset.UTC));
    private final SubscriptionJobs jobs = new SubscriptionJobs(
            queryRepository, service, props, Clock.fixed(NOW, ZoneOffset.UTC));

    @AfterEach
    void cleanUp() {
        TenantContext.clear();
    }

    @Test
    void expiresPastDueAndLeavesRenewedUntouched() {
        Subscription expired = new Subscription();
        expired.setId("sub1");
        expired.setShopId("shop1");
        expired.setPlan(Plan.STARTER);
        expired.setStatus(SubscriptionStatus.ACTIVE);
        expired.setCurrentPeriodEnd(NOW.minusSeconds(60));
        when(subscriptionRepository.findByIdAndShopId("sub1", "shop1")).thenReturn(Optional.of(expired));
        when(subscriptionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Subscription out = SystemActorScope.runAs("shop1",
                com.sellerdesk.common.security.SystemActor.system(), () -> service.expire("sub1"));
        assertThat(out).isNotNull();
        assertThat(out.getPlan()).isEqualTo(Plan.FREE);
        assertThat(out.getStatus()).isEqualTo(SubscriptionStatus.EXPIRED);
        assertThat(out.getCurrentPeriodEnd()).isNull();

        // Renewed before lock: left untouched.
        Subscription renewed = new Subscription();
        renewed.setId("sub2");
        renewed.setShopId("shop2");
        renewed.setPlan(Plan.PRO);
        renewed.setStatus(SubscriptionStatus.ACTIVE);
        renewed.setCurrentPeriodEnd(NOW.plusSeconds(86400));
        when(subscriptionRepository.findByIdAndShopId("sub2", "shop2")).thenReturn(Optional.of(renewed));

        Subscription out2 = SystemActorScope.runAs("shop2",
                com.sellerdesk.common.security.SystemActor.system(), () -> service.expire("sub2"));
        assertThat(out2).isNull();
        verify(subscriptionRepository, never()).save(renewed);
        assertThat(TenantContext.getShopId()).isNull();
    }

    @Test
    void failureInOneShopDoesNotStopOthersAndTenantContextIsCleared() {
        when(queryRepository.findExpiredPaidStubs(NOW)).thenReturn(List.of(
                new ExpiredStub("sub1", "shop1"),
                new ExpiredStub("sub2", "shop2")));

        when(subscriptionRepository.findByIdAndShopId("sub1", "shop1")).thenThrow(new RuntimeException("db glitch"));

        Subscription good = new Subscription();
        good.setId("sub2");
        good.setShopId("shop2");
        good.setPlan(Plan.PRO);
        good.setStatus(SubscriptionStatus.ACTIVE);
        good.setCurrentPeriodEnd(NOW.minusSeconds(10));
        when(subscriptionRepository.findByIdAndShopId("sub2", "shop2")).thenReturn(Optional.of(good));
        when(subscriptionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        jobs.runExpirySweep();

        verify(subscriptionRepository).save(good);
        assertThat(good.getPlan()).isEqualTo(Plan.FREE);
        assertThat(TenantContext.getShopId()).isNull();
    }
}
