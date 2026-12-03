package com.sellerdesk.platform.service;

import com.sellerdesk.analytics.service.AnalyticsRange;
import com.sellerdesk.audit.model.AuditScope;
import com.sellerdesk.audit.service.AuditAction;
import com.sellerdesk.audit.service.Audited;
import com.sellerdesk.auth.model.User;
import com.sellerdesk.common.config.CacheConfig;
import com.sellerdesk.common.dto.AddressDto;
import com.sellerdesk.common.dto.PageResponse;
import com.sellerdesk.common.error.FieldValidationException;
import com.sellerdesk.common.security.AppUserDetails;
import com.sellerdesk.common.security.AppUserDetailsService;
import com.sellerdesk.common.security.CurrentUser;
import com.sellerdesk.common.security.SystemActor;
import com.sellerdesk.common.security.SystemActorScope;
import com.sellerdesk.common.transaction.TransactionRunner;
import com.sellerdesk.common.util.Normalize;
import com.sellerdesk.order.service.OrderRules;
import com.sellerdesk.platform.dto.ChangePlanRequest;
import com.sellerdesk.platform.dto.PlatformAuditLogResponse;
import com.sellerdesk.platform.dto.PlatformPlanRequestRow;
import com.sellerdesk.platform.dto.PlatformShopDetailResponse;
import com.sellerdesk.platform.dto.PlatformShopDetailResponse.OwnerSummary;
import com.sellerdesk.platform.dto.PlatformShopRow;
import com.sellerdesk.platform.repository.PlatformShopQueryRepository;
import com.sellerdesk.platform.repository.PlatformShopQueryRepository.AuditPage;
import com.sellerdesk.platform.repository.PlatformShopQueryRepository.PlanRequestPage;
import com.sellerdesk.platform.repository.PlatformShopQueryRepository.ShopOrderStats;
import com.sellerdesk.platform.repository.PlatformShopQueryRepository.ShopPage;
import com.sellerdesk.shop.model.Shop;
import com.sellerdesk.shop.model.ShopStatus;
import com.sellerdesk.subscription.dto.PlanRequestResponse;
import com.sellerdesk.subscription.dto.SubscriptionResponse;
import com.sellerdesk.subscription.model.Plan;
import com.sellerdesk.subscription.model.PlanRequest;
import com.sellerdesk.subscription.model.PlanRequestStatus;
import com.sellerdesk.subscription.service.SubscriptionErrors;
import com.sellerdesk.subscription.service.SubscriptionService;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;

/**
 * Platform operator actions over shops, plans, upgrade requests, and audit logs
 * (docs/modules/PLATFORM.md §6–§7).
 */
@Service
@RequiredArgsConstructor
public class PlatformShopService {

    public record ShopMutationResult(PlatformShopDetailResponse shop, boolean changed) {
    }

    private final PlatformShopQueryRepository repository;
    private final SubscriptionService subscriptionService;
    private final AppUserDetailsService userDetailsService;
    private final TransactionRunner transactionRunner;
    private final CurrentUser currentUser;
    private final Clock clock;

    public PageResponse<PlatformShopRow> listShops(String status, String plan, String q, int page, int size) {
        ShopStatus parsedStatus = parseEnum(ShopStatus.class, status, "status");
        Plan parsedPlan = parseEnum(Plan.class, plan, "plan");
        String currentPeriod = YearMonth.now(clock.withZone(OrderRules.SHOP_ZONE)).toString();
        ShopPage found = repository.listShops(parsedStatus, parsedPlan, q, currentPeriod, page, size);
        return PageResponse.of(found.content(), page, size, found.totalElements());
    }

    public PlatformShopDetailResponse getShop(String shopId) {
        Shop shop = repository.requireShop(shopId);
        return toDetail(shop);
    }

    @CacheEvict(cacheNames = CacheConfig.PLATFORM_STATS, allEntries = true)
    @Audited(
            action = AuditAction.PLATFORM_SHOP_SUSPENDED,
            targetType = "SHOP",
            targetId = "#shopId",
            shopId = "#shopId",
            condition = "#result.changed()",
            summary = "'Shop suspended: ' + #result.shop().name()",
            details = {"reason=#reason"})
    public ShopMutationResult suspendShop(String shopId, String reason) {
        Shop existing = repository.requireShop(shopId);
        if (existing.getStatus() == ShopStatus.SUSPENDED) {
            return new ShopMutationResult(toDetail(existing), false);
        }
        Instant now = Instant.now(clock);
        Optional<Shop> updated = repository.suspendIfActive(shopId, currentUser.userId(), reason, now);
        if (updated.isEmpty()) {
            return new ShopMutationResult(toDetail(repository.requireShop(shopId)), false);
        }
        List<String> affectedUsers = repository.revokeAllUsersInShop(shopId, now);
        for (String userId : affectedUsers) {
            userDetailsService.evictFromCache(userId);
        }
        userDetailsService.evictShopStatus(shopId);
        return new ShopMutationResult(toDetail(updated.get()), true);
    }

    @CacheEvict(cacheNames = CacheConfig.PLATFORM_STATS, allEntries = true)
    @Audited(
            action = AuditAction.PLATFORM_SHOP_ACTIVATED,
            targetType = "SHOP",
            targetId = "#shopId",
            shopId = "#shopId",
            condition = "#result.changed()",
            summary = "'Shop activated: ' + #result.shop().name()")
    public ShopMutationResult activateShop(String shopId) {
        Shop existing = repository.requireShop(shopId);
        if (existing.getStatus() == ShopStatus.ACTIVE) {
            return new ShopMutationResult(toDetail(existing), false);
        }
        Optional<Shop> updated = repository.activateIfSuspended(shopId, Instant.now(clock));
        if (updated.isEmpty()) {
            return new ShopMutationResult(toDetail(repository.requireShop(shopId)), false);
        }
        userDetailsService.evictShopStatus(shopId);
        return new ShopMutationResult(toDetail(updated.get()), true);
    }

    @CacheEvict(cacheNames = CacheConfig.PLATFORM_STATS, allEntries = true)
    @Audited(
            action = AuditAction.PLATFORM_PLAN_CHANGED,
            targetType = "SUBSCRIPTION",
            targetId = "#shopId",
            shopId = "#shopId",
            summary = "'Platform changed plan to ' + #request.plan().name()",
            details = {"plan=#request.plan().name()", "note=#request.note()"})
    public SubscriptionResponse changePlan(String shopId, ChangePlanRequest request) {
        repository.requireShop(shopId);
        SystemActor actor = platformActor();
        return SystemActorScope.runAs(shopId, actor,
                () -> subscriptionService.changePlanFromPlatform(request.plan(), request.periodDays(), actor));
    }

    public PageResponse<PlatformPlanRequestRow> listPlanRequests(String status, int page, int size) {
        PlanRequestStatus parsed = status == null || status.isBlank()
                ? PlanRequestStatus.PENDING_APPROVAL
                : parseEnum(PlanRequestStatus.class, status, "status");
        PlanRequestPage found = repository.listPlanRequests(parsed, page, size);
        return PageResponse.of(found.content(), page, size, found.totalElements());
    }

    @CacheEvict(cacheNames = CacheConfig.PLATFORM_STATS, allEntries = true)
    @Audited(
            action = AuditAction.PLATFORM_UPGRADE_APPROVED,
            targetType = "SUBSCRIPTION",
            targetId = "#result.id()",
            shopId = "#result.shopId()",
            summary = "'Approved upgrade to ' + #result.toPlan().name()",
            details = {"fromPlan=#result.fromPlan().name()", "toPlan=#result.toPlan().name()", "note=#note"})
    public PlatformPlanRequestRow approvePlanRequest(String requestId, String note) {
        PlanRequest req = repository.findPlanRequestById(requestId)
                .orElseThrow(SubscriptionErrors::planRequestNotFound);
        if (req.getStatus() != PlanRequestStatus.PENDING_APPROVAL) {
            throw SubscriptionErrors.planRequestNotPending();
        }
        SystemActor actor = platformActor();
        String shopName = repository.findShopName(req.getShopId());
        PlanRequestResponse saved = transactionRunner.run(() ->
                SystemActorScope.runAs(req.getShopId(), actor,
                        () -> subscriptionService.approveRequestFromPlatform(requestId, note, actor)));
        return toPlatformRow(saved, shopName);
    }

    @CacheEvict(cacheNames = CacheConfig.PLATFORM_STATS, allEntries = true)
    @Audited(
            action = AuditAction.PLATFORM_UPGRADE_REJECTED,
            targetType = "SUBSCRIPTION",
            targetId = "#result.id()",
            shopId = "#result.shopId()",
            summary = "'Rejected upgrade to ' + #result.toPlan().name()",
            details = {"fromPlan=#result.fromPlan().name()", "toPlan=#result.toPlan().name()", "note=#note"})
    public PlatformPlanRequestRow rejectPlanRequest(String requestId, String note) {
        PlanRequest req = repository.findPlanRequestById(requestId)
                .orElseThrow(SubscriptionErrors::planRequestNotFound);
        if (req.getStatus() != PlanRequestStatus.PENDING_APPROVAL) {
            throw SubscriptionErrors.planRequestNotPending();
        }
        SystemActor actor = platformActor();
        String shopName = repository.findShopName(req.getShopId());
        PlanRequestResponse saved = SystemActorScope.runAs(req.getShopId(), actor,
                () -> subscriptionService.rejectRequestFromPlatform(requestId, note, actor));
        return toPlatformRow(saved, shopName);
    }

    public PageResponse<PlatformAuditLogResponse> listAuditLogs(
            String shopId, String scope, String action, String from, String to, int page, int size) {
        AnalyticsRange range = AnalyticsRange.parse(from, to, clock);
        AuditScope parsedScope = parseEnum(AuditScope.class, scope, "scope");
        AuditAction parsedAction = parseEnum(AuditAction.class, action, "action");
        AuditPage found = repository.searchAuditLogs(
                Normalize.trimToNull(shopId), parsedScope, parsedAction, range.start(), range.end(), page, size);
        return PageResponse.of(found.content(), page, size, found.totalElements());
    }

    private PlatformShopDetailResponse toDetail(Shop shop) {
        User owner = repository.findOwner(shop.getOwnerUserId()).orElse(null);
        OwnerSummary ownerSummary = owner == null
                ? null
                : new OwnerSummary(owner.getId(), owner.getName(), owner.getEmail(), owner.getLastLoginAt());
        ShopOrderStats counts = repository.loadShopCounts(shop.getId());
        SubscriptionResponse subscription = SystemActorScope.runAs(shop.getId(), SystemActor.system(),
                subscriptionService::getForTenantContext);
        return new PlatformShopDetailResponse(
                shop.getId(),
                shop.getName(),
                shop.getPhone(),
                shop.getEmail(),
                AddressDto.from(shop.getAddress()),
                shop.getFacebookPageUrl(),
                shop.getStatus(),
                shop.getCreatedAt(),
                ownerSummary,
                counts.staffCount(),
                subscription.plan(),
                subscription,
                subscription.usage(),
                counts.productCount(),
                counts.orderCount(),
                counts.lastOrderAt(),
                shop.getSuspendedAt(),
                shop.getSuspendReason());
    }

    private SystemActor platformActor() {
        AppUserDetails admin = currentUser.details();
        return new SystemActor(admin.userId(), admin.name());
    }

    private static PlatformPlanRequestRow toPlatformRow(PlanRequestResponse r, String shopName) {
        return new PlatformPlanRequestRow(
                r.id(), r.shopId(), shopName == null ? "Unknown shop" : shopName,
                r.requestId(), r.fromPlan(), r.toPlan(), r.amount(), r.payment(), r.status(),
                r.decidedByName(), r.decidedAt(), r.decisionNote(), r.createdByName(), r.createdAt());
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String value, String field) {
        String clean = Normalize.trimToNull(value);
        if (clean == null) {
            return null;
        }
        try {
            return Enum.valueOf(type, clean.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new FieldValidationException(field, "invalid " + field + ": " + clean);
        }
    }
}
