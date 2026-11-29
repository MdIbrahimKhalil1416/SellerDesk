package com.sellerdesk.cod.service;

import com.sellerdesk.cod.model.SettlementStatus;

/**
 * A courier payment was recorded on a settlement (docs/modules/NOTIFICATIONS.md §3). Published after
 * the conditional update succeeded (no transaction around it).
 *
 * @param shopId       from our own settlement record
 * @param number       display number, {@code STL-12}
 * @param difference   received − expected after this payment, poisha (negative = the courier paid less)
 * @param paymentCount payments on the settlement after this one
 */
public record SettlementPaymentRecordedEvent(String shopId, String settlementId, String number, long difference,
                                             int paymentCount, SettlementStatus status) {
}
