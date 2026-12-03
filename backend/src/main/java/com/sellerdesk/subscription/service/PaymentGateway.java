package com.sellerdesk.subscription.service;

import com.sellerdesk.subscription.model.PaymentStatus;
import com.sellerdesk.subscription.model.Plan;

/**
 * Payment gateway abstraction for subscription upgrades (docs/modules/SUBSCRIPTION.md §8).
 */
public interface PaymentGateway {

    PaymentResult charge(String shopId, Plan plan, long amountPoisha, String idempotencyKey);

    PaymentResult refund(String paymentReference);

    record PaymentResult(PaymentStatus status, String reference, String failureReason) {
    }
}
