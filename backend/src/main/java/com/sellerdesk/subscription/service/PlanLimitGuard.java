package com.sellerdesk.subscription.service;

import com.sellerdesk.common.security.SystemActor;
import com.sellerdesk.common.security.TenantContext;
import com.sellerdesk.order.service.OrderRules;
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
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

/**
 * Single reusable plan limit enforcement guard (docs/modules/SUBSCRIPTION.md §5).
 *
 * <p>Always resolves the tenant from {@link TenantContext#requireShopId()}. Missing subscription
 * documents fall back safely to {@code default-plan}.
 */
@Component
@RequiredArgsConstructor
public class PlanLimitGuard {

    private static final Duration USAGE_TTL_AFTER_MONTH = Duration.ofDays(400);

    private final SubscriptionProperties properties;
    private final SubscriptionRepository subscriptionRepository;
    private final SubscriptionUsageRepository usageRepository;
    private final SubscriptionQueryRepository queryRepository;
    private final Clock clock;

    /**
     * Throws {@link PlanLimitExceededException} ({@code 402 PLAN_LIMIT_REACHED}) if creating one
     * more resource of {@code type} would exceed the current plan's configured limit.
     */
    public void check(LimitType type) {
        String shopId = TenantContext.requireShopId();
        Subscription subscription = ensureSubscription(shopId);
        Plan plan = subscription.getPlan();
        int limit = properties.limit(plan, type);
        if (limit < 0) {
            return;
        }
        int used = countUsage(shopId, type);
        if (used >= limit) {
            throw new PlanLimitExceededException(type, limit, used, plan);
        }
    }

    /**
     * Ensures the current shop's subscription and current-month usage document exist before a
     * multi-document transaction starts, so WiredTiger snapshot reads inside the transaction
     * always see the counter row cleanly.
     */
    public void prepareOrderSlot() {
        String shopId = TenantContext.requireShopId();
        ensureSubscription(shopId);
        YearMonth month = currentDhakaMonth();
        queryRepository.ensureUsageDocument(shopId, month.toString(), expiresAtFor(month));
    }

    /**
     * Atomically reserves one {@link LimitType#ORDERS_PER_MONTH} slot in the caller's active
     * transaction, so a rolled-back order creation automatically returns the slot. Unlimited plans
     * ({@code -1}) still increment the counter for statistics.
     */
    public void consumeOrder() {
        String shopId = TenantContext.requireShopId();
        Subscription subscription = ensureSubscription(shopId);
        Plan plan = subscription.getPlan();
        int limit = properties.limit(plan, LimitType.ORDERS_PER_MONTH);
        YearMonth month = currentDhakaMonth();
        String period = month.toString();

        if (limit == 0) {
            int used = currentOrderCount(shopId, period);
            throw new PlanLimitExceededException(LimitType.ORDERS_PER_MONTH, 0, used, plan);
        }

        Optional<SubscriptionUsage> incremented = queryRepository.incrementOrderUsageIfBelow(shopId, period, limit);
        if (incremented.isPresent()) {
            return;
        }

        Optional<SubscriptionUsage> existing = usageRepository.findByShopIdAndPeriod(shopId, period);
        if (existing.isEmpty()) {
            try {
                queryRepository.insertInitialUsage(shopId, period, 1, expiresAtFor(month));
                return;
            } catch (DuplicateKeyException e) {
                if (queryRepository.incrementOrderUsageIfBelow(shopId, period, limit).isPresent()) {
                    return;
                }
            }
        }

        int used = Math.max(limit, currentOrderCount(shopId, period));
        throw new PlanLimitExceededException(LimitType.ORDERS_PER_MONTH, limit, used, plan);
    }

    /** Current usage across all metered dimensions for the authenticated shop. */
    public Map<LimitType, Integer> usageSummary(String shopId) {
        Map<LimitType, Integer> usage = new EnumMap<>(LimitType.class);
        for (LimitType type : LimitType.values()) {
            usage.put(type, countUsage(shopId, type));
        }
        return usage;
    }

    /** Returns the shop's subscription, creating the default plan if absent (safety net). */
    public Subscription ensureSubscription(String shopId) {
        return subscriptionRepository.findByShopId(shopId)
                .orElseGet(() -> createDefaultSafetyNet(shopId));
    }

    private Subscription createDefaultSafetyNet(String shopId) {
        Subscription sub = buildDefaultSubscription(shopId, SystemActor.system().userId(),
                SystemActor.system().name(), Instant.now(clock));
        try {
            return subscriptionRepository.insert(sub);
        } catch (DuplicateKeyException e) {
            return subscriptionRepository.findByShopId(shopId).orElseThrow(() -> e);
        }
    }

    Subscription buildDefaultSubscription(String shopId, String actorId, String actorName, Instant now) {
        Subscription sub = new Subscription();
        sub.setShopId(shopId);
        sub.setPlan(properties.defaultPlan());
        sub.setStatus(SubscriptionStatus.ACTIVE);
        sub.setChangedBy(actorId);
        sub.setChangedByName(actorName);
        sub.setChangedAt(now);
        return sub;
    }

    private int countUsage(String shopId, LimitType type) {
        return switch (type) {
            case ORDERS_PER_MONTH -> currentOrderCount(shopId, currentDhakaMonth().toString());
            case ACTIVE_PRODUCTS -> queryRepository.countActiveProducts(shopId);
            case STAFF_USERS -> queryRepository.countStaffUsers(shopId, Instant.now(clock));
        };
    }

    private int currentOrderCount(String shopId, String period) {
        return usageRepository.findByShopIdAndPeriod(shopId, period)
                .map(SubscriptionUsage::getOrdersCreated)
                .orElse(0);
    }

    private YearMonth currentDhakaMonth() {
        return YearMonth.now(clock.withZone(OrderRules.SHOP_ZONE));
    }

    private static Instant expiresAtFor(YearMonth month) {
        Instant periodEnd = month.atEndOfMonth().plusDays(1).atStartOfDay(OrderRules.SHOP_ZONE).toInstant();
        return periodEnd.plus(USAGE_TTL_AFTER_MONTH);
    }
}
