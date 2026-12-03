package com.sellerdesk.subscription.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.sellerdesk.subscription.model.LimitType;
import com.sellerdesk.subscription.model.Plan;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.EnumMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SubscriptionPropertiesTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void defaultsAreValid() {
        assertThat(validator.validate(SubscriptionProperties.defaults())).isEmpty();
    }

    @Test
    void rejectsUnsupportedPaymentProvider() {
        SubscriptionProperties bad = new SubscriptionProperties(
                Plan.FREE, 30, true, "0 10 0 * * *", "BKASH", "OK",
                SubscriptionProperties.defaults().plans());
        assertThat(validator.validate(bad)).isNotEmpty();
    }

    @Test
    void rejectsLimitBelowMinusOneOrMissingLimit() {
        SubscriptionProperties defaults = SubscriptionProperties.defaults();
        Map<Plan, SubscriptionProperties.PlanDefinition> badPlans = new EnumMap<>(defaults.plans());
        badPlans.put(Plan.FREE, new SubscriptionProperties.PlanDefinition(0L, Map.of(
                LimitType.ORDERS_PER_MONTH, -2,
                LimitType.ACTIVE_PRODUCTS, 30,
                LimitType.STAFF_USERS, 1)));
        SubscriptionProperties bad = new SubscriptionProperties(
                Plan.FREE, 30, true, "0 10 0 * * *", "MOCK", "OK", badPlans);
        assertThat(validator.validate(bad)).isNotEmpty();

        Map<Plan, SubscriptionProperties.PlanDefinition> missingLimit = new EnumMap<>(defaults.plans());
        missingLimit.put(Plan.STARTER, new SubscriptionProperties.PlanDefinition(50_000L, Map.of(
                LimitType.ORDERS_PER_MONTH, 1000)));
        SubscriptionProperties incomplete = new SubscriptionProperties(
                Plan.FREE, 30, true, "0 10 0 * * *", "MOCK", "OK", missingLimit);
        assertThat(validator.validate(incomplete)).isNotEmpty();
    }
}
