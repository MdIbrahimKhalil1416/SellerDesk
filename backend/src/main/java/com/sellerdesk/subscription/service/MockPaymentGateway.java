package com.sellerdesk.subscription.service;

import com.sellerdesk.subscription.config.SubscriptionProperties;
import com.sellerdesk.subscription.model.PaymentStatus;
import com.sellerdesk.subscription.model.Plan;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Development and test mock gateway selected by {@code sellerdesk.subscription.payment-provider=MOCK}
 * (docs/modules/SUBSCRIPTION.md §8). Never logs payment credentials.
 */
@Component
@RequiredArgsConstructor
public class MockPaymentGateway implements PaymentGateway {

    private final SubscriptionProperties properties;

    @Override
    public PaymentResult charge(String shopId, Plan plan, long amountPoisha, String idempotencyKey) {
        if ("FAIL".equalsIgnoreCase(properties.mockPaymentMode())) {
            return new PaymentResult(PaymentStatus.FAILED, "MOCK-FAIL-" + UUID.randomUUID(),
                    "Mock payment declined");
        }
        return new PaymentResult(PaymentStatus.PAID, "MOCK-" + UUID.randomUUID(), null);
    }

    @Override
    public PaymentResult refund(String paymentReference) {
        return new PaymentResult(PaymentStatus.REFUNDED, "MOCK-REFUND-" + UUID.randomUUID(), null);
    }
}
