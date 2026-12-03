package com.sellerdesk.subscription.dto;

import com.sellerdesk.subscription.model.PaymentInfo;
import com.sellerdesk.subscription.model.Plan;
import com.sellerdesk.subscription.model.PlanRequest;
import com.sellerdesk.subscription.model.PlanRequestStatus;
import java.time.Instant;

/** Public view of a shop's plan upgrade request (docs/modules/SUBSCRIPTION.md §4.3, §7). */
public record PlanRequestResponse(
        String id,
        String shopId,
        String requestId,
        Plan fromPlan,
        Plan toPlan,
        long amount,
        PaymentInfo payment,
        PlanRequestStatus status,
        String decidedByName,
        Instant decidedAt,
        String decisionNote,
        String createdByName,
        Instant createdAt) {

    public static PlanRequestResponse from(PlanRequest doc) {
        return new PlanRequestResponse(
                doc.getId(),
                doc.getShopId(),
                doc.getRequestId(),
                doc.getFromPlan(),
                doc.getToPlan(),
                doc.getAmount(),
                doc.getPayment(),
                doc.getStatus(),
                doc.getDecidedByName(),
                doc.getDecidedAt(),
                doc.getDecisionNote(),
                doc.getCreatedByName(),
                doc.getCreatedAt());
    }
}
