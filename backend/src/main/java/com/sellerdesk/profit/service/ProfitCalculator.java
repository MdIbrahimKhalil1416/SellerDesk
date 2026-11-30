package com.sellerdesk.profit.service;

import com.sellerdesk.analytics.service.Rates;
import com.sellerdesk.profit.dto.ProfitResponses;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * The profit formula (docs/modules/PROFIT.md §4), pure: facts in, summary out. No database, no
 * clock, so every rule is unit-tested with fixed numbers ({@code ProfitCalculatorTest}).
 *
 * <pre>
 * netProfit = revenue − costOfGoods − courierCharges − codFees
 *           − returnFees − damagedCost − missingCost − expenses
 * </pre>
 *
 * <p>Integer poisha only; {@code Math.addExact} / {@code multiplyExact} so an overflow fails loudly
 * instead of wrapping into a wrong number.
 */
public final class ProfitCalculator {

    private ProfitCalculator() {
    }

    /**
     * Delivered orders of the range, grouped by whether their cost and courier fees are known.
     * {@code cogs}, {@code courierCharges} and {@code codFees} are only meaningful for the included
     * group ({@code costed && feesKnown}).
     */
    public record OrderGroup(boolean costed, boolean feesKnown, long orders, long revenue, long cogs,
                             long courierCharges, long codFees) {
    }

    /** One item of a return. The counts are {@code null} until the return is received. */
    public record ReturnItemFact(Long unitCost, int expectedQuantity, Integer damagedQuantity, Integer missingQuantity) {
    }

    /** A {@code RECEIVED} or {@code CLOSED} return whose loss date is in the range. */
    public record ReturnFact(boolean rto, Long returnShippingLoss, List<ReturnItemFact> items) {
    }

    /** What one return adds, or why it is left out. */
    record ReturnLoss(ProfitResponses.Reason excludedBecause, long fee, long damaged, long missing) {
    }

    public static ProfitResponses.Summary summary(LocalDate from, LocalDate to, Instant computedAt, boolean partial,
                                                  List<OrderGroup> orders, List<ReturnFact> returns,
                                                  long expenses, long pendingReturns) {
        long includedOrders = 0;
        long revenue = 0;
        long cogs = 0;
        long courierCharges = 0;
        long codFees = 0;
        long excludedCount = 0;
        long excludedRevenue = 0;
        long costUnknownCount = 0;
        long costUnknownRevenue = 0;
        long feesUnknownCount = 0;
        long feesUnknownRevenue = 0;
        for (OrderGroup g : orders) {
            if (g.costed() && g.feesKnown()) {
                includedOrders += g.orders();
                revenue = Math.addExact(revenue, g.revenue());
                cogs = Math.addExact(cogs, g.cogs());
                courierCharges = Math.addExact(courierCharges, g.courierCharges());
                codFees = Math.addExact(codFees, g.codFees());
                continue;
            }
            // An order with both problems counts once in the total and once under each reason.
            excludedCount += g.orders();
            excludedRevenue = Math.addExact(excludedRevenue, g.revenue());
            if (!g.costed()) {
                costUnknownCount += g.orders();
                costUnknownRevenue = Math.addExact(costUnknownRevenue, g.revenue());
            }
            if (!g.feesKnown()) {
                feesUnknownCount += g.orders();
                feesUnknownRevenue = Math.addExact(feesUnknownRevenue, g.revenue());
            }
        }

        long includedReturns = 0;
        long returnFees = 0;
        long damagedCost = 0;
        long missingCost = 0;
        long lossNotEntered = 0;
        long returnCostUnknown = 0;
        long afterDeliveryCount = 0;
        long afterDeliveryUnits = 0;
        for (ReturnFact r : returns) {
            ReturnLoss loss = returnLoss(r);
            if (loss.excludedBecause() == ProfitResponses.Reason.LOSS_NOT_ENTERED) {
                lossNotEntered++;
                continue;
            }
            if (loss.excludedBecause() == ProfitResponses.Reason.COST_UNKNOWN) {
                returnCostUnknown++;
                continue;
            }
            includedReturns++;
            returnFees = Math.addExact(returnFees, loss.fee());
            damagedCost = Math.addExact(damagedCost, loss.damaged());
            missingCost = Math.addExact(missingCost, loss.missing());
            if (!r.rto()) {
                afterDeliveryCount++;
                for (ReturnItemFact item : r.items()) {
                    afterDeliveryUnits += item.expectedQuantity();
                }
            }
        }

        long grossProfit = Math.subtractExact(revenue, cogs);
        long net = grossProfit;
        for (long cost : new long[] {courierCharges, codFees, returnFees, damagedCost, missingCost, expenses}) {
            net = Math.subtractExact(net, cost);
        }
        return new ProfitResponses.Summary(from, to, computedAt, partial,
                revenue, cogs, grossProfit, marginBasisPoints(grossProfit, revenue),
                courierCharges, codFees,
                returnFees, damagedCost, missingCost,
                expenses,
                net,
                includedOrders,
                new ProfitResponses.ExcludedOrders(excludedCount, excludedRevenue,
                        new ProfitResponses.CountAndRevenue(costUnknownCount, costUnknownRevenue),
                        new ProfitResponses.CountAndRevenue(feesUnknownCount, feesUnknownRevenue)),
                includedReturns,
                new ProfitResponses.ExcludedReturns(lossNotEntered + returnCostUnknown, lossNotEntered, returnCostUnknown),
                pendingReturns,
                new ProfitResponses.AfterDeliveryReturns(afterDeliveryCount, afterDeliveryUnits));
    }

    /**
     * One return's loss (docs/modules/PROFIT.md §4.3): the fee always; damaged and missing units only
     * for RTO (an after-delivery return's goods are already in the delivered order's cost of goods).
     */
    static ReturnLoss returnLoss(ReturnFact r) {
        if (r.returnShippingLoss() == null) {
            return new ReturnLoss(ProfitResponses.Reason.LOSS_NOT_ENTERED, 0, 0, 0);
        }
        long damaged = 0;
        long missing = 0;
        if (r.rto()) {
            for (ReturnItemFact item : r.items()) {
                int d = item.damagedQuantity() == null ? 0 : item.damagedQuantity();
                int m = item.missingQuantity() == null ? 0 : item.missingQuantity();
                if (d + m == 0) {
                    continue;
                }
                if (item.unitCost() == null) {
                    return new ReturnLoss(ProfitResponses.Reason.COST_UNKNOWN, 0, 0, 0);
                }
                damaged = Math.addExact(damaged, Math.multiplyExact(item.unitCost(), d));
                missing = Math.addExact(missing, Math.multiplyExact(item.unitCost(), m));
            }
        }
        return new ReturnLoss(null, r.returnShippingLoss(), damaged, missing);
    }

    /** {@code grossProfit × 10000 / revenue}, rounded half up (also for a negative profit); {@code null} without revenue. */
    public static Integer marginBasisPoints(long grossProfit, long revenue) {
        if (revenue <= 0) {
            return null;
        }
        if (grossProfit >= 0) {
            return Rates.basisPoints(grossProfit, revenue);
        }
        return -Rates.basisPoints(-grossProfit, revenue);
    }
}
