package com.sellerdesk.profit.dto;

import com.sellerdesk.expense.model.ExpenseCategory;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Response records of {@code /profit/*} (docs/modules/PROFIT.md §7.2). Money in poisha (signed where
 * it can be a loss), margins in basis points (10000 = 100 %), {@code null} when there is no revenue.
 */
public final class ProfitResponses {

    private ProfitResponses() {
    }

    /** Why a delivered order or a return is left out of profit. */
    public enum Reason {
        COST_UNKNOWN, FEES_UNKNOWN, LOSS_NOT_ENTERED
    }

    public record CountAndRevenue(long count, long revenue) {
    }

    public record ExcludedOrders(long count, long revenue, CountAndRevenue costUnknown, CountAndRevenue feesUnknown) {
    }

    public record ExcludedReturns(long count, long lossNotEntered, long costUnknown) {
    }

    public record AfterDeliveryReturns(long count, long units) {
    }

    /**
     * {@code netProfit = revenue − costOfGoods − courierCharges − codFees − returnFees − damagedCost −
     * missingCost − expenses}.
     *
     * @param partial true when the range includes today (Dhaka), which is not finished yet
     */
    public record Summary(LocalDate from, LocalDate to, Instant computedAt, boolean partial,
                          long revenue, long costOfGoods, long grossProfit, Integer grossMarginBasisPoints,
                          long courierCharges, long codFees,
                          long returnFees, long damagedCost, long missingCost,
                          long expenses,
                          long netProfit,
                          long includedOrders, ExcludedOrders excludedOrders,
                          long includedReturns, ExcludedReturns excludedReturns, long pendingReturns,
                          AfterDeliveryReturns afterDeliveryReturns) {
    }

    /** One product (or variant) of {@code /profit/products}; {@code variantId} etc. only at variant level. */
    public record ProductRow(String productId, String variantId, String name, String variantName, String sku,
                             long quantity, long revenue, long cost, long grossProfit, Integer marginBasisPoints) {
    }

    /** Units of this product sold in orders whose cost is unknown (not in any margin). */
    public record UncostedRow(String productId, String variantId, String name, String variantName, String sku,
                              long excludedUnits, long excludedRevenue) {
    }

    public record Products(LocalDate from, LocalDate to, Instant computedAt, String level, String sort,
                           List<ProductRow> rows, List<UncostedRow> uncosted) {
    }

    public record CategoryTotal(ExpenseCategory category, long total, long count) {
    }

    public record ExpensesByCategory(LocalDate from, LocalDate to, Instant computedAt, List<CategoryTotal> categories,
                                     long total, long count) {
    }

    public record ExcludedOrderRow(String orderId, String orderNumber, Instant deliveredAt, long total, List<Reason> reasons) {
    }

    public record ExcludedOrderPage(LocalDate from, LocalDate to, Instant computedAt, List<ExcludedOrderRow> content,
                                    int page, int size, long totalElements, int totalPages) {
    }
}
