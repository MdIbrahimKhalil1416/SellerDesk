package com.sellerdesk.profit.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.sellerdesk.profit.dto.ProfitResponses;
import com.sellerdesk.profit.service.ProfitCalculator.OrderGroup;
import com.sellerdesk.profit.service.ProfitCalculator.ReturnFact;
import com.sellerdesk.profit.service.ProfitCalculator.ReturnItemFact;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The profit formula with the fixed numbers of docs/modules/PROFIT.md §9.1, computed by hand there. */
class ProfitCalculatorTest {

    private static final LocalDate FROM = LocalDate.of(2026, 11, 1);
    private static final LocalDate TO = LocalDate.of(2026, 11, 30);
    private static final Instant NOW = Instant.parse("2026-12-01T00:00:00Z");

    /** The worked example as the pipelines hand it over. */
    private static List<OrderGroup> workedExampleOrders() {
        return List.of(
                // O1 201000 + O2 96000 + O8 46000; cost 120000 + 55000 + 25000; fees 3 × 6000, 2010 + 960 + 460
                new OrderGroup(true, true, 3, 343_000, 200_000, 18_000, 3_430),
                // O3: MUG has no cost (its cogs is a partial number and must never be used)
                new OrderGroup(false, true, 1, 36_000, 0, 6_000, 360),
                // O4: shipped by hand, no fees
                new OrderGroup(true, false, 1, 56_000, 30_000, 0, 0));
    }

    private static List<ReturnFact> workedExampleReturns() {
        return List.of(
                new ReturnFact(true, 6_000L, List.of(new ReturnItemFact(30_000L, 3, 1, 0))),    // R1 RTO, 1 damaged
                new ReturnFact(false, 6_000L, List.of(new ReturnItemFact(30_000L, 1, 1, 0)))); // R2 after delivery
    }

    @Test
    void workedExample() {
        ProfitResponses.Summary s = ProfitCalculator.summary(FROM, TO, NOW, false,
                workedExampleOrders(), workedExampleReturns(), 55_000, 1);

        assertThat(s.revenue()).isEqualTo(343_000);
        assertThat(s.costOfGoods()).isEqualTo(200_000);
        assertThat(s.grossProfit()).isEqualTo(143_000);
        assertThat(s.grossMarginBasisPoints()).isEqualTo(4169);     // 4169.09 → 4169
        assertThat(s.courierCharges()).isEqualTo(18_000);
        assertThat(s.codFees()).isEqualTo(3_430);
        assertThat(s.returnFees()).isEqualTo(12_000);
        assertThat(s.damagedCost()).isEqualTo(30_000);              // R1 only; R2's goods are in O1's cost
        assertThat(s.missingCost()).isZero();
        assertThat(s.expenses()).isEqualTo(55_000);
        assertThat(s.netProfit()).isEqualTo(24_570);
        assertThat(s.includedOrders()).isEqualTo(3);
        assertThat(s.excludedOrders()).isEqualTo(new ProfitResponses.ExcludedOrders(2, 92_000,
                new ProfitResponses.CountAndRevenue(1, 36_000), new ProfitResponses.CountAndRevenue(1, 56_000)));
        assertThat(s.includedReturns()).isEqualTo(2);
        assertThat(s.excludedReturns()).isEqualTo(new ProfitResponses.ExcludedReturns(0, 0, 0));
        assertThat(s.pendingReturns()).isEqualTo(1);
        assertThat(s.afterDeliveryReturns()).isEqualTo(new ProfitResponses.AfterDeliveryReturns(1, 1));
    }

    @Test
    void shortHandCheckExample() {
        // docs/modules/PROFIT.md §11.1: revenue 10,600; COGS 6,000; courier 600 + COD 106;
        // return fee 120 + damaged 200; expenses 1,300 -> net profit 2,274 taka (227,400 poisha).
        ProfitResponses.Summary s = ProfitCalculator.summary(FROM, TO, NOW, false,
                List.of(new OrderGroup(true, true, 1, 1_060_000, 600_000, 60_000, 10_600)),
                List.of(new ReturnFact(true, 12_000L, List.of(
                        new ReturnItemFact(10_000L, 2, 2, 0),
                        new ReturnItemFact(10_000L, 1, 0, 0)))), // restockable = no loss
                130_000, 0);

        assertThat(s.revenue()).isEqualTo(1_060_000);
        assertThat(s.costOfGoods()).isEqualTo(600_000);
        assertThat(s.grossProfit()).isEqualTo(460_000);
        assertThat(s.courierCharges()).isEqualTo(60_000);
        assertThat(s.codFees()).isEqualTo(10_600);
        assertThat(s.returnFees()).isEqualTo(12_000);
        assertThat(s.damagedCost()).isEqualTo(20_000);
        assertThat(s.missingCost()).isZero();
        assertThat(s.expenses()).isEqualTo(130_000);
        assertThat(s.netProfit()).isEqualTo(227_400);
    }

    @Test
    void octoberIsALoss() {
        // O7 only: 56000 − 30000 − 6000 − 560, expenses E5 30000.
        ProfitResponses.Summary s = ProfitCalculator.summary(FROM, TO, NOW, false,
                List.of(new OrderGroup(true, true, 1, 56_000, 30_000, 6_000, 560)), List.of(), 30_000, 0);
        assertThat(s.netProfit()).isEqualTo(-10_560);
        assertThat(s.grossMarginBasisPoints()).isEqualTo(4643);     // 26000 / 56000 = 4642.86 → 4643
    }

    @Test
    void anOrderWithBothProblemsCountsOnceInTheTotalAndUnderEachReason() {
        ProfitResponses.Summary s = ProfitCalculator.summary(FROM, TO, NOW, false,
                List.of(new OrderGroup(false, false, 2, 70_000, 0, 0, 0)), List.of(), 0, 0);
        assertThat(s.excludedOrders()).isEqualTo(new ProfitResponses.ExcludedOrders(2, 70_000,
                new ProfitResponses.CountAndRevenue(2, 70_000), new ProfitResponses.CountAndRevenue(2, 70_000)));
        assertThat(s.revenue()).isZero();
        assertThat(s.grossMarginBasisPoints()).isNull();            // no revenue → no margin
        assertThat(s.netProfit()).isZero();
    }

    @Test
    void missingUnitsAreALossForRtoOnly() {
        // TEE expected 3 → restockable 1, damaged 1, missing 1; loss 6000.
        ReturnFact rto = new ReturnFact(true, 6_000L, List.of(new ReturnItemFact(30_000L, 3, 1, 1)));
        ReturnFact afterDelivery = new ReturnFact(false, 6_000L, List.of(new ReturnItemFact(30_000L, 3, 1, 1)));

        ProfitResponses.Summary s = ProfitCalculator.summary(FROM, TO, NOW, false, List.of(), List.of(rto), 0, 0);
        assertThat(s.returnFees()).isEqualTo(6_000);
        assertThat(s.damagedCost()).isEqualTo(30_000);
        assertThat(s.missingCost()).isEqualTo(30_000);
        assertThat(s.netProfit()).isEqualTo(-66_000);

        ProfitResponses.Summary s2 = ProfitCalculator.summary(FROM, TO, NOW, false, List.of(), List.of(afterDelivery), 0, 0);
        assertThat(s2.returnFees()).isEqualTo(6_000);
        assertThat(s2.damagedCost()).isZero();
        assertThat(s2.missingCost()).isZero();
        assertThat(s2.netProfit()).isEqualTo(-6_000);
    }

    @Test
    void returnsWithoutLossOrWithUnknownCostAreLeftOut() {
        ReturnFact noLoss = new ReturnFact(true, null, List.of(new ReturnItemFact(30_000L, 1, 1, 0)));
        ReturnFact unknownCost = new ReturnFact(true, 6_000L, List.of(new ReturnItemFact(null, 2, 1, 0)));
        // Unknown cost does not matter when nothing was damaged or lost (all back on the shelf).
        ReturnFact allRestocked = new ReturnFact(true, 6_000L, List.of(new ReturnItemFact(null, 2, 0, 0)));

        ProfitResponses.Summary s = ProfitCalculator.summary(FROM, TO, NOW, false, List.of(),
                List.of(noLoss, unknownCost, allRestocked), 0, 0);
        assertThat(s.excludedReturns()).isEqualTo(new ProfitResponses.ExcludedReturns(2, 1, 1));
        assertThat(s.includedReturns()).isEqualTo(1);
        assertThat(s.returnFees()).isEqualTo(6_000);
        assertThat(s.damagedCost()).isZero();
    }

    @Test
    void marginRoundsHalfUpAlsoWhenNegative() {
        assertThat(ProfitCalculator.marginBasisPoints(1, 3)).isEqualTo(3333);       // 3333.33
        assertThat(ProfitCalculator.marginBasisPoints(2, 3)).isEqualTo(6667);       // 6666.67
        assertThat(ProfitCalculator.marginBasisPoints(-2, 3)).isEqualTo(-6667);
        assertThat(ProfitCalculator.marginBasisPoints(5, 0)).isNull();
    }
}
