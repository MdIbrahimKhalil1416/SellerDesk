package com.sellerdesk.subscription.config;

import com.sellerdesk.subscription.model.LimitType;
import com.sellerdesk.subscription.model.Plan;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.EnumMap;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Subscription plan definitions, limits, payment provider and expiry schedule
 * (docs/modules/SUBSCRIPTION.md §3).
 */
@Validated
@ConfigurationProperties(prefix = "sellerdesk.subscription")
public record SubscriptionProperties(
        @NotNull @DefaultValue("FREE") Plan defaultPlan,
        @Min(1) @DefaultValue("30") int periodDays,
        @DefaultValue("true") boolean jobsEnabled,
        @NotBlank @DefaultValue("0 10 0 * * *") String expiryCron,
        @NotBlank @DefaultValue("MOCK") String paymentProvider,
        @NotBlank @DefaultValue("OK") String mockPaymentMode,
        @NotNull Map<Plan, @Valid PlanDefinition> plans) {

    public record PlanDefinition(
            @Min(0) long price,
            @NotNull Map<LimitType, Integer> limits) {
    }

    @AssertTrue(message = "sellerdesk.subscription.payment-provider must be MOCK")
    public boolean isPaymentProviderValid() {
        return "MOCK".equals(paymentProvider);
    }

    @AssertTrue(message = "sellerdesk.subscription.mock-payment-mode must be OK or FAIL")
    public boolean isMockPaymentModeValid() {
        return "OK".equals(mockPaymentMode) || "FAIL".equals(mockPaymentMode);
    }

    @AssertTrue(message = "sellerdesk.subscription.plans must define FREE, STARTER and PRO with valid limits (-1 or >= 0) for all limit types")
    public boolean isPlansValid() {
        if (plans == null || plans.size() < Plan.values().length) {
            return false;
        }
        for (Plan plan : Plan.values()) {
            PlanDefinition def = plans.get(plan);
            if (def == null || def.price() < 0 || def.limits() == null) {
                return false;
            }
            for (LimitType type : LimitType.values()) {
                Integer limit = def.limits().get(type);
                if (limit == null || limit < -1) {
                    return false;
                }
            }
        }
        return true;
    }

    public PlanDefinition definition(Plan plan) {
        return plans.get(plan);
    }

    public int limit(Plan plan, LimitType type) {
        return definition(plan).limits().get(type);
    }

    /** Standard defaults for unit tests. */
    public static SubscriptionProperties defaults() {
        return defaultsWithMockMode("OK");
    }

    public static SubscriptionProperties defaultsWithMockMode(String mockMode) {
        Map<Plan, PlanDefinition> map = new EnumMap<>(Plan.class);
        map.put(Plan.FREE, new PlanDefinition(0L, Map.of(
                LimitType.ORDERS_PER_MONTH, 100,
                LimitType.ACTIVE_PRODUCTS, 30,
                LimitType.STAFF_USERS, 1)));
        map.put(Plan.STARTER, new PlanDefinition(50_000L, Map.of(
                LimitType.ORDERS_PER_MONTH, 1_000,
                LimitType.ACTIVE_PRODUCTS, 300,
                LimitType.STAFF_USERS, 5)));
        map.put(Plan.PRO, new PlanDefinition(150_000L, Map.of(
                LimitType.ORDERS_PER_MONTH, -1,
                LimitType.ACTIVE_PRODUCTS, -1,
                LimitType.STAFF_USERS, 20)));
        return new SubscriptionProperties(Plan.FREE, 30, true, "0 10 0 * * *", "MOCK", mockMode, map);
    }
}
