package com.sellerdesk.customer.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.sellerdesk.common.config.AppProperties;
import com.sellerdesk.customer.dto.RiskResponse;
import com.sellerdesk.customer.model.RiskFlagType;
import com.sellerdesk.customer.model.RiskLevel;
import com.sellerdesk.customer.model.RiskRuleCode;
import java.time.Instant;
import java.util.EnumMap;
import org.junit.jupiter.api.Test;

class RiskCalculatorTest {

    private static final AppProperties.Risk DEFAULTS = AppProperties.Risk.defaults();
    private static final Instant NOW = Instant.parse("2026-12-03T10:00:00Z");

    @Test
    void handCheckExampleScores75High() {
        // 5 finished, 3 returned (60%) -> 40; COD 6,000 taka (600000), no advance -> +15 +10;
        // 1 return 10 days ago -> +10 -> 75, HIGH.
        RiskInputs inputs = new RiskInputs(5, 2, 3, 0, 0, 10, 600_000L, 0L, RiskFlagType.NONE, null);
        RiskResponse res = RiskCalculator.evaluate(inputs, DEFAULTS, NOW);

        assertThat(res.score()).isEqualTo(75);
        assertThat(res.level()).isEqualTo(RiskLevel.HIGH);
        assertThat(res.reasons()).extracting(RiskResponse.Reason::code)
                .containsExactly(
                        RiskRuleCode.RTO_RATE_HIGH,
                        RiskRuleCode.HIGH_COD,
                        RiskRuleCode.NO_ADVANCE_HIGH_COD,
                        RiskRuleCode.RECENT_RETURN);
    }

    @Test
    void rtoThresholdsAreMutuallyExclusiveAndRespectMinFinished() {
        // 1 of 1 returned: finished < minFinished(2) -> neither RTO rule, just 0
        RiskResponse belowMin = RiskCalculator.evaluate(
                new RiskInputs(1, 0, 1, 0, 0, null, null, null, RiskFlagType.NONE, null), DEFAULTS, NOW);
        assertThat(belowMin.reasons()).isEmpty();
        assertThat(belowMin.score()).isZero();

        // 1 of 2 returned (50%) -> RTO_RATE_HIGH only, never RTO_RATE_MEDIUM
        RiskResponse high = RiskCalculator.evaluate(
                new RiskInputs(2, 1, 1, 0, 0, null, null, null, RiskFlagType.NONE, null), DEFAULTS, NOW);
        assertThat(high.reasons()).extracting(RiskResponse.Reason::code).containsExactly(RiskRuleCode.RTO_RATE_HIGH);
        assertThat(high.score()).isEqualTo(40);

        // 1 of 3 returned (33%) -> RTO_RATE_MEDIUM
        RiskResponse medium = RiskCalculator.evaluate(
                new RiskInputs(3, 2, 1, 0, 0, null, null, null, RiskFlagType.NONE, null), DEFAULTS, NOW);
        assertThat(medium.reasons()).extracting(RiskResponse.Reason::code).containsExactly(RiskRuleCode.RTO_RATE_MEDIUM);
        assertThat(medium.score()).isEqualTo(20);

        // 1 of 5 returned (20% < 25%) -> neither
        RiskResponse low = RiskCalculator.evaluate(
                new RiskInputs(5, 4, 1, 0, 0, null, null, null, RiskFlagType.NONE, null), DEFAULTS, NOW);
        assertThat(low.reasons()).isEmpty();
        assertThat(low.score()).isZero();
    }

    @Test
    void levelBoundariesAndCapAt100() {
        // 29 -> LOW, 30 -> MEDIUM, 59 -> MEDIUM, 60 -> HIGH
        var customWeights = new EnumMap<>(DEFAULTS.weights());
        customWeights.put(RiskRuleCode.NEW_CUSTOMER, 29);
        AppProperties.Risk cfg29 = withWeights(customWeights);
        assertThat(RiskCalculator.evaluate(RiskInputs.forNewCustomer(null, null), cfg29, NOW).level())
                .isEqualTo(RiskLevel.LOW);

        customWeights.put(RiskRuleCode.NEW_CUSTOMER, 30);
        assertThat(RiskCalculator.evaluate(RiskInputs.forNewCustomer(null, null), withWeights(customWeights), NOW).level())
                .isEqualTo(RiskLevel.MEDIUM);

        customWeights.put(RiskRuleCode.NEW_CUSTOMER, 59);
        assertThat(RiskCalculator.evaluate(RiskInputs.forNewCustomer(null, null), withWeights(customWeights), NOW).level())
                .isEqualTo(RiskLevel.MEDIUM);

        customWeights.put(RiskRuleCode.NEW_CUSTOMER, 60);
        assertThat(RiskCalculator.evaluate(RiskInputs.forNewCustomer(null, null), withWeights(customWeights), NOW).level())
                .isEqualTo(RiskLevel.HIGH);

        // Cap at 100 when sum > 100
        RiskInputs maxInputs = new RiskInputs(4, 1, 1, 2, 3, 5, 600_000L, 0L, RiskFlagType.NONE, null);
        // RTO_HIGH(40) + CANCEL_HIGH(15) + HIGH_COD(15) + NO_ADVANCE(10) + OPEN_ORDERS(10) + RECENT_RETURN(10) = 100
        customWeights.put(RiskRuleCode.RTO_RATE_HIGH, 80);
        RiskResponse capped = RiskCalculator.evaluate(maxInputs, withWeights(customWeights), NOW);
        assertThat(capped.score()).isEqualTo(100);
        assertThat(capped.level()).isEqualTo(RiskLevel.HIGH);
    }

    @Test
    void flagsForceHighWithoutAddingScoreAndZeroWeightDisablesRule() {
        var zeroNew = new EnumMap<>(DEFAULTS.weights());
        zeroNew.put(RiskRuleCode.NEW_CUSTOMER, 0);
        RiskResponse disabled = RiskCalculator.evaluate(
                RiskInputs.forNewCustomer(null, null), withWeights(zeroNew), NOW);
        assertThat(disabled.score()).isZero();
        assertThat(disabled.reasons()).isEmpty();

        RiskResponse flagged = RiskCalculator.evaluate(
                new RiskInputs(5, 5, 0, 0, 0, null, null, null, RiskFlagType.REQUIRE_ADVANCE, "Refused last time"),
                DEFAULTS, NOW);
        assertThat(flagged.score()).isZero();
        assertThat(flagged.level()).isEqualTo(RiskLevel.HIGH);
        assertThat(flagged.flag()).isEqualTo(RiskFlagType.REQUIRE_ADVANCE);
        assertThat(flagged.reasons()).extracting(RiskResponse.Reason::code)
                .containsExactly(RiskRuleCode.FLAG_REQUIRE_ADVANCE);
    }

    private static AppProperties.Risk withWeights(EnumMap<RiskRuleCode, Integer> weights) {
        return new AppProperties.Risk(DEFAULTS.minFinished(), DEFAULTS.highCodAmount(),
                DEFAULTS.openOrdersLimit(), DEFAULTS.recentReturnDays(), DEFAULTS.thresholds(),
                weights, DEFAULTS.rates());
    }
}
