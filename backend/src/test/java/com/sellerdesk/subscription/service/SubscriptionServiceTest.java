package com.sellerdesk.subscription.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.sellerdesk.common.error.AppException;
import com.sellerdesk.common.error.FieldValidationException;
import com.sellerdesk.common.security.AppUserDetails;
import com.sellerdesk.common.security.CurrentUser;
import com.sellerdesk.common.security.Permission;
import com.sellerdesk.common.security.Role;
import com.sellerdesk.subscription.config.SubscriptionProperties;
import com.sellerdesk.subscription.dto.PlanRequestResponse;
import com.sellerdesk.subscription.dto.UpgradeRequestDto;
import com.sellerdesk.subscription.model.PaymentInfo;
import com.sellerdesk.subscription.model.PaymentStatus;
import com.sellerdesk.subscription.model.Plan;
import com.sellerdesk.subscription.model.PlanRequest;
import com.sellerdesk.subscription.model.PlanRequestStatus;
import com.sellerdesk.subscription.model.Subscription;
import com.sellerdesk.subscription.model.SubscriptionStatus;
import com.sellerdesk.subscription.repository.PlanRequestRepository;
import com.sellerdesk.subscription.repository.SubscriptionRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SubscriptionServiceTest {

    private static final String SHOP = "650000000000000000000001";
    private static final Instant NOW = Instant.parse("2026-12-03T10:00:00Z");

    private final SubscriptionRepository subscriptionRepository = mock(SubscriptionRepository.class);
    private final PlanRequestRepository planRequestRepository = mock(PlanRequestRepository.class);
    private final PlanLimitGuard planLimitGuard = mock(PlanLimitGuard.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);

    @BeforeEach
    void setUp() {
        when(currentUser.shopId()).thenReturn(SHOP);
        AppUserDetails owner = new AppUserDetails("u1", SHOP, "owner@example.com", "Owner",
                "hash", Role.SHOP_OWNER, EnumSet.allOf(Permission.class), true, 0);
        when(currentUser.details()).thenReturn(owner);
        Subscription sub = new Subscription();
        sub.setId("sub1");
        sub.setShopId(SHOP);
        sub.setPlan(Plan.FREE);
        sub.setStatus(SubscriptionStatus.ACTIVE);
        when(planLimitGuard.ensureSubscription(SHOP)).thenReturn(sub);
        when(planRequestRepository.insert(any(PlanRequest.class))).thenAnswer(inv -> {
            PlanRequest pr = inv.getArgument(0);
            if (pr.getId() == null) {
                pr.setId("pr1");
            }
            return pr;
        });
        when(planRequestRepository.save(any(PlanRequest.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private SubscriptionService service(String mockMode) {
        SubscriptionProperties props = SubscriptionProperties.defaultsWithMockMode(mockMode);
        return new SubscriptionService(props, subscriptionRepository, planRequestRepository, planLimitGuard,
                new MockPaymentGateway(props), currentUser, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void upgradeOkCreatesPendingApprovalRequest() {
        String reqId = UUID.randomUUID().toString();
        when(planRequestRepository.findByShopIdAndRequestId(SHOP, reqId)).thenReturn(Optional.empty());
        when(planRequestRepository.existsByShopIdAndStatus(SHOP, PlanRequestStatus.PENDING_APPROVAL)).thenReturn(false);

        SubscriptionService.UpgradeRequestResult res = service("OK")
                .requestUpgrade(new UpgradeRequestDto(reqId, Plan.STARTER));

        assertThat(res.created()).isTrue();
        assertThat(res.request().status()).isEqualTo(PlanRequestStatus.PENDING_APPROVAL);
        assertThat(res.request().payment().status()).isEqualTo(PaymentStatus.PAID);
        assertThat(res.request().payment().reference()).startsWith("MOCK-");
        assertThat(res.request().amount()).isEqualTo(50_000L);
    }

    @Test
    void upgradeFailRecordsPaymentFailedAndThrows402() {
        String reqId = UUID.randomUUID().toString();
        when(planRequestRepository.findByShopIdAndRequestId(SHOP, reqId)).thenReturn(Optional.empty());
        when(planRequestRepository.existsByShopIdAndStatus(SHOP, PlanRequestStatus.PENDING_APPROVAL)).thenReturn(false);

        assertThatThrownBy(() -> service("FAIL").requestUpgrade(new UpgradeRequestDto(reqId, Plan.STARTER)))
                .isInstanceOf(AppException.class)
                .satisfies(ex -> {
                    AppException ae = (AppException) ex;
                    assertThat(ae.getStatus().value()).isEqualTo(402);
                    assertThat(ae.getCode()).isEqualTo("PAYMENT_FAILED");
                });

        verify(planRequestRepository).insert(any(PlanRequest.class));
    }

    @Test
    void idempotentReplayReturnsExistingWithoutChargingAgain() {
        String reqId = UUID.randomUUID().toString();
        PlanRequest existing = new PlanRequest();
        existing.setId("pr-existing");
        existing.setShopId(SHOP);
        existing.setRequestId(reqId);
        existing.setFromPlan(Plan.FREE);
        existing.setToPlan(Plan.PRO);
        existing.setStatus(PlanRequestStatus.PENDING_APPROVAL);
        when(planRequestRepository.findByShopIdAndRequestId(SHOP, reqId)).thenReturn(Optional.of(existing));

        SubscriptionService.UpgradeRequestResult res = service("FAIL")
                .requestUpgrade(new UpgradeRequestDto(reqId, Plan.PRO));
        assertThat(res.created()).isFalse();
        assertThat(res.request().id()).isEqualTo("pr-existing");
    }

    @Test
    void secondPendingRequestReturns409AndSamePlanReturns400() {
        String reqId = UUID.randomUUID().toString();
        when(planRequestRepository.findByShopIdAndRequestId(SHOP, reqId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service("OK").requestUpgrade(new UpgradeRequestDto(reqId, Plan.FREE)))
                .isInstanceOf(FieldValidationException.class);

        when(planRequestRepository.existsByShopIdAndStatus(SHOP, PlanRequestStatus.PENDING_APPROVAL)).thenReturn(true);
        assertThatThrownBy(() -> service("OK").requestUpgrade(new UpgradeRequestDto(reqId, Plan.STARTER)))
                .isInstanceOf(AppException.class)
                .satisfies(ex -> assertThat(((AppException) ex).getStatus().value()).isEqualTo(409));
    }

    @Test
    void cancelPendingRefundsAndUpdatesStatus() {
        PlanRequest req = new PlanRequest();
        req.setId("pr1");
        req.setShopId(SHOP);
        req.setStatus(PlanRequestStatus.PENDING_APPROVAL);
        req.setPayment(PaymentInfo.paid("MOCK", "MOCK-123", NOW));
        when(planRequestRepository.findByIdAndShopId("pr1", SHOP)).thenReturn(Optional.of(req));

        PlanRequestResponse res = service("OK").cancelUpgradeRequest("pr1");
        assertThat(res.status()).isEqualTo(PlanRequestStatus.CANCELLED);
        assertThat(res.payment().status()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(res.payment().refundReference()).startsWith("MOCK-REFUND-");
    }
}
