package com.sellerdesk.customer.service;

import com.sellerdesk.customer.model.RiskFlagType;

/** Pure inputs to {@link RiskCalculator} (docs/modules/RISK.md §3, §7). */
public record RiskInputs(
        int totalOrders,
        int deliveredOrders,
        int returnedOrders,
        int cancelledOrders,
        long openOrders,
        Integer recentReturnDaysAgo,
        Long codAmount,
        Long advancePaid,
        RiskFlagType flag,
        String flagReason) {

    public static RiskInputs forNewCustomer(Long codAmount, Long advancePaid) {
        return new RiskInputs(0, 0, 0, 0, 0, null, codAmount, advancePaid, RiskFlagType.NONE, null);
    }
}
