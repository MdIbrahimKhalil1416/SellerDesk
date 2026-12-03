package com.sellerdesk.subscription.model;

import java.time.Instant;

/** Embedded payment record inside {@link PlanRequest}. */
public record PaymentInfo(
        String provider,
        String reference,
        PaymentStatus status,
        Instant paidAt,
        String failureReason,
        String refundReference,
        Instant refundedAt) {

    public static PaymentInfo paid(String provider, String reference, Instant paidAt) {
        return new PaymentInfo(provider, reference, PaymentStatus.PAID, paidAt, null, null, null);
    }

    public static PaymentInfo failed(String provider, String reference, String failureReason) {
        return new PaymentInfo(provider, reference, PaymentStatus.FAILED, null, failureReason, null, null);
    }

    public PaymentInfo refunded(String refundRef, Instant at) {
        return new PaymentInfo(provider, reference, PaymentStatus.REFUNDED, paidAt, failureReason, refundRef, at);
    }
}
