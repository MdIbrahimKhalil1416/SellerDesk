package com.sellerdesk.subscription.service;

import com.sellerdesk.audit.service.AuditAction;
import com.sellerdesk.audit.service.Audited;
import com.sellerdesk.common.dto.PageResponse;
import com.sellerdesk.common.error.FieldValidationException;
import com.sellerdesk.common.security.AppUserDetails;
import com.sellerdesk.common.security.CurrentUser;
import com.sellerdesk.common.security.SystemActor;
import com.sellerdesk.common.security.TenantContext;
import com.sellerdesk.subscription.config.SubscriptionProperties;
import com.sellerdesk.subscription.dto.PlanOptionResponse;
import com.sellerdesk.subscription.dto.PlanRequestResponse;
import com.sellerdesk.subscription.dto.SubscriptionResponse;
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
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

/**
 * Subscription lifecycle, plan catalog, upgrade requests, and expiry transitions
 * (docs/modules/SUBSCRIPTION.md).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SubscriptionService {

    public record UpgradeRequestResult(PlanRequestResponse request, boolean created) {
    }

    private final SubscriptionProperties properties;
    private final SubscriptionRepository subscriptionRepository;
    private final PlanRequestRepository planRequestRepository;
    private final PlanLimitGuard planLimitGuard;
    private final PaymentGateway paymentGateway;
    private final CurrentUser currentUser;
    private final Clock clock;

    /**
     * Provisions the configured default plan when a new shop registers (runs inside the caller's
     * transaction). Idempotent if the subscription already exists.
     */
    public void createDefaultForNewShop(String shopId, String ownerUserId, String ownerName) {
        if (subscriptionRepository.findByShopId(shopId).isPresent()) {
            return;
        }
        Subscription sub = planLimitGuard.buildDefaultSubscription(shopId, ownerUserId, ownerName, Instant.now(clock));
        try {
            subscriptionRepository.insert(sub);
        } catch (DuplicateKeyException ignored) {
            // Already provisioned.
        }
    }

    public SubscriptionResponse getCurrent() {
        return getForTenant(currentUser.shopId());
    }

    /** Variant for {@code SystemActorScope.runAs(shopId, ...)} calls from the platform module. */
    public SubscriptionResponse getForTenantContext() {
        return getForTenant(TenantContext.requireShopId());
    }

    private SubscriptionResponse getForTenant(String shopId) {
        Subscription sub = planLimitGuard.ensureSubscription(shopId);
        PlanRequestResponse pending = planRequestRepository
                .findFirstByShopIdAndStatusOrderByCreatedAtDesc(shopId, PlanRequestStatus.PENDING_APPROVAL)
                .map(PlanRequestResponse::from)
                .orElse(null);
        return new SubscriptionResponse(
                sub.getPlan(),
                sub.getStatus(),
                sub.getCurrentPeriodStart(),
                sub.getCurrentPeriodEnd(),
                properties.definition(sub.getPlan()).limits(),
                planLimitGuard.usageSummary(shopId),
                pending);
    }

    public List<PlanOptionResponse> listPlans() {
        return Arrays.stream(Plan.values())
                .map(plan -> new PlanOptionResponse(
                        plan,
                        properties.definition(plan).price(),
                        properties.definition(plan).limits()))
                .toList();
    }

    @Audited(action = AuditAction.PLAN_UPGRADE_REQUESTED, targetType = "SUBSCRIPTION",
            targetId = "#result.request().id()", condition = "#result.created()",
            summary = "'Upgrade requested to ' + #result.request().toPlan().name()",
            details = {
                    "fromPlan=#result.request().fromPlan().name()",
                    "toPlan=#result.request().toPlan().name()",
                    "amount=#result.request().amount()"
            })
    public UpgradeRequestResult requestUpgrade(UpgradeRequestDto dto) {
        String shopId = currentUser.shopId();
        AppUserDetails actor = currentUser.details();
        String requestId = dto.requestId().trim().toLowerCase(Locale.ROOT);

        Optional<PlanRequest> earlier = planRequestRepository.findByShopIdAndRequestId(shopId, requestId);
        if (earlier.isPresent()) {
            return new UpgradeRequestResult(PlanRequestResponse.from(earlier.get()), false);
        }

        Subscription current = planLimitGuard.ensureSubscription(shopId);
        if (!dto.toPlan().isHigherThan(current.getPlan())) {
            throw new FieldValidationException("toPlan",
                    "Target plan must be higher than current plan " + current.getPlan().name());
        }
        if (planRequestRepository.existsByShopIdAndStatus(shopId, PlanRequestStatus.PENDING_APPROVAL)) {
            throw SubscriptionErrors.planRequestPending();
        }

        long amount = properties.definition(dto.toPlan()).price();
        PaymentGateway.PaymentResult charge = paymentGateway.charge(shopId, dto.toPlan(), amount, requestId);
        Instant now = Instant.now(clock);

        PlanRequest entity = new PlanRequest();
        entity.setShopId(shopId);
        entity.setRequestId(requestId);
        entity.setFromPlan(current.getPlan());
        entity.setToPlan(dto.toPlan());
        entity.setAmount(amount);
        entity.setCreatedBy(actor.userId());
        entity.setCreatedByName(actor.name());
        entity.setCreatedAt(now);

        if (charge.status() == PaymentStatus.FAILED) {
            entity.setStatus(PlanRequestStatus.PAYMENT_FAILED);
            entity.setPayment(PaymentInfo.failed(properties.paymentProvider(), charge.reference(), charge.failureReason()));
            try {
                planRequestRepository.insert(entity);
            } catch (DuplicateKeyException e) {
                return replay(shopId, requestId, e);
            }
            throw SubscriptionErrors.paymentFailed(charge.failureReason());
        }

        entity.setStatus(PlanRequestStatus.PENDING_APPROVAL);
        entity.setPayment(PaymentInfo.paid(properties.paymentProvider(), charge.reference(), now));
        try {
            PlanRequest saved = planRequestRepository.insert(entity);
            return new UpgradeRequestResult(PlanRequestResponse.from(saved), true);
        } catch (DuplicateKeyException e) {
            return replay(shopId, requestId, e);
        }
    }

    public PageResponse<PlanRequestResponse> listUpgradeRequests(int page, int size) {
        String shopId = currentUser.shopId();
        Page<PlanRequest> found = planRequestRepository.findByShopIdOrderByCreatedAtDesc(
                shopId, PageRequest.of(page, size));
        return PageResponse.of(
                found.getContent().stream().map(PlanRequestResponse::from).toList(),
                page,
                size,
                found.getTotalElements());
    }

    public PlanRequestResponse cancelUpgradeRequest(String id) {
        String shopId = currentUser.shopId();
        PlanRequest request = planRequestRepository.findByIdAndShopId(id, shopId)
                .orElseThrow(SubscriptionErrors::planRequestNotFound);
        if (request.getStatus() != PlanRequestStatus.PENDING_APPROVAL) {
            throw SubscriptionErrors.planRequestNotPending();
        }
        String paymentRef = request.getPayment() != null ? request.getPayment().reference() : null;
        PaymentGateway.PaymentResult refund = paymentGateway.refund(paymentRef);
        Instant now = Instant.now(clock);
        request.setStatus(PlanRequestStatus.CANCELLED);
        if (request.getPayment() != null) {
            request.setPayment(request.getPayment().refunded(refund.reference(), now));
        }
        PlanRequest saved = planRequestRepository.save(request);
        return PlanRequestResponse.from(saved);
    }

    /**
     * Re-checks the subscription under {@code shopId} and expires it back to {@code FREE} with
     * status {@code EXPIRED} if its paid period has elapsed. Intended for {@link SubscriptionJobs}
     * inside {@code SystemActorScope.runAs(...)}.
     */
    @Audited(action = AuditAction.PLAN_EXPIRED, targetType = "SUBSCRIPTION",
            targetId = "#result.id()", condition = "#result != null",
            summary = "'Paid plan expired; moved to ' + #result.plan().name()",
            details = {"plan=#result.plan().name()"})
    public Subscription expire(String subscriptionId) {
        String shopId = TenantContext.requireShopId();
        Subscription sub = subscriptionRepository.findByIdAndShopId(subscriptionId, shopId).orElse(null);
        if (sub == null) {
            return null;
        }
        Instant now = Instant.now(clock);
        if (sub.getPlan() == properties.defaultPlan()
                || sub.getCurrentPeriodEnd() == null
                || sub.getCurrentPeriodEnd().isAfter(now)) {
            return null;
        }
        Plan previous = sub.getPlan();
        SystemActor system = SystemActor.system();
        sub.setPlan(properties.defaultPlan());
        sub.setStatus(SubscriptionStatus.EXPIRED);
        sub.setCurrentPeriodStart(null);
        sub.setCurrentPeriodEnd(null);
        sub.setChangedBy(system.userId());
        sub.setChangedByName(system.name());
        sub.setChangedAt(now);
        Subscription saved = subscriptionRepository.save(sub);
        log.info("Expired subscription {} for shop {} from {} to {}",
                saved.getId(), shopId, previous, saved.getPlan());
        return saved;
    }

    /** Platform plan override executed inside {@code SystemActorScope.runAs(shopId, adminActor, ...)}. */
    public SubscriptionResponse changePlanFromPlatform(Plan targetPlan, Integer periodDays, SystemActor actor) {
        String shopId = TenantContext.requireShopId();
        Subscription sub = planLimitGuard.ensureSubscription(shopId);
        Instant now = Instant.now(clock);
        int days = periodDays != null ? periodDays : properties.periodDays();
        sub.setPlan(targetPlan);
        sub.setStatus(SubscriptionStatus.ACTIVE);
        if (targetPlan == Plan.FREE) {
            sub.setCurrentPeriodStart(null);
            sub.setCurrentPeriodEnd(null);
        } else {
            sub.setCurrentPeriodStart(now);
            sub.setCurrentPeriodEnd(now.plus(Duration.ofDays(days)));
        }
        sub.setChangedBy(actor.userId());
        sub.setChangedByName(actor.name());
        sub.setChangedAt(now);
        subscriptionRepository.save(sub);
        return getForTenant(shopId);
    }

    /** Approves a pending upgrade request and updates/extends the shop's plan in the caller's tx. */
    public PlanRequestResponse approveRequestFromPlatform(String requestId, String note, SystemActor actor) {
        String shopId = TenantContext.requireShopId();
        PlanRequest req = planRequestRepository.findByIdAndShopId(requestId, shopId)
                .orElseThrow(SubscriptionErrors::planRequestNotFound);
        if (req.getStatus() != PlanRequestStatus.PENDING_APPROVAL) {
            throw SubscriptionErrors.planRequestNotPending();
        }

        Instant now = Instant.now(clock);
        int days = properties.periodDays();
        Subscription sub = planLimitGuard.ensureSubscription(shopId);
        if (sub.getPlan() == req.getToPlan()
                && sub.getCurrentPeriodEnd() != null
                && sub.getCurrentPeriodEnd().isAfter(now)) {
            sub.setCurrentPeriodEnd(sub.getCurrentPeriodEnd().plus(Duration.ofDays(days)));
        } else {
            sub.setCurrentPeriodStart(now);
            sub.setCurrentPeriodEnd(now.plus(Duration.ofDays(days)));
        }
        sub.setPlan(req.getToPlan());
        sub.setStatus(SubscriptionStatus.ACTIVE);
        sub.setChangedBy(actor.userId());
        sub.setChangedByName(actor.name());
        sub.setChangedAt(now);
        subscriptionRepository.save(sub);

        req.setStatus(PlanRequestStatus.APPROVED);
        req.setDecidedBy(actor.userId());
        req.setDecidedByName(actor.name());
        req.setDecidedAt(now);
        req.setDecisionNote(note == null || note.isBlank() ? null : note.trim());
        return PlanRequestResponse.from(planRequestRepository.save(req));
    }

    /** Rejects a pending upgrade request and refunds its mock payment. */
    public PlanRequestResponse rejectRequestFromPlatform(String requestId, String note, SystemActor actor) {
        String shopId = TenantContext.requireShopId();
        PlanRequest req = planRequestRepository.findByIdAndShopId(requestId, shopId)
                .orElseThrow(SubscriptionErrors::planRequestNotFound);
        if (req.getStatus() != PlanRequestStatus.PENDING_APPROVAL) {
            throw SubscriptionErrors.planRequestNotPending();
        }
        Instant now = Instant.now(clock);
        if (req.getPayment() != null) {
            PaymentGateway.PaymentResult refund = paymentGateway.refund(req.getPayment().reference());
            req.setPayment(req.getPayment().refunded(refund.reference(), now));
        }
        req.setStatus(PlanRequestStatus.REJECTED);
        req.setDecidedBy(actor.userId());
        req.setDecidedByName(actor.name());
        req.setDecidedAt(now);
        req.setDecisionNote(note.trim());
        return PlanRequestResponse.from(planRequestRepository.save(req));
    }

    private UpgradeRequestResult replay(String shopId, String requestId, DuplicateKeyException cause) {
        PlanRequest existing = planRequestRepository.findByShopIdAndRequestId(shopId, requestId)
                .orElseThrow(() -> cause);
        return new UpgradeRequestResult(PlanRequestResponse.from(existing), false);
    }
}
