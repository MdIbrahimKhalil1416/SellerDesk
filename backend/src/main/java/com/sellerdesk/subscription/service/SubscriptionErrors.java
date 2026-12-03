package com.sellerdesk.subscription.service;

import com.sellerdesk.common.error.AppException;
import com.sellerdesk.common.error.BusinessRuleException;
import com.sellerdesk.common.error.ResourceNotFoundException;
import org.springframework.http.HttpStatus;

/** Stable HTTP error codes for the Subscription module (docs/modules/SUBSCRIPTION.md §7). */
public final class SubscriptionErrors {

    private SubscriptionErrors() {
    }

    public static AppException paymentFailed(String reason) {
        String msg = (reason == null || reason.isBlank())
                ? "Subscription payment failed. Your current plan was not changed."
                : reason;
        return new BusinessRuleException(HttpStatus.PAYMENT_REQUIRED, "PAYMENT_FAILED", msg);
    }

    public static AppException planRequestPending() {
        return new BusinessRuleException(HttpStatus.CONFLICT, "PLAN_REQUEST_PENDING",
                "You already have a pending upgrade request. Wait for review or cancel it first.");
    }

    public static AppException planRequestNotPending() {
        return new BusinessRuleException(HttpStatus.CONFLICT, "PLAN_REQUEST_NOT_PENDING",
                "Only pending upgrade requests can be cancelled.");
    }

    public static AppException planRequestNotFound() {
        return new ResourceNotFoundException("PLAN_REQUEST_NOT_FOUND", "Upgrade request not found");
    }
}
