package com.sellerdesk.platform.dto;

import com.sellerdesk.subscription.model.PaymentInfo;
import com.sellerdesk.subscription.model.Plan;
import com.sellerdesk.subscription.model.PlanRequest;
import com.sellerdesk.subscription.model.PlanRequestStatus;
import java.time.Instant;

/** Plan upgrade request item in the platform review queue ({@code GET /api/v1/platform/plan-requests}). */
public record PlatformPlanRequestRow(
        String id,
        String shopId,
        String shopName,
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

    public static PlatformPlanRequestRow from(PlanRequest doc, String shopName) {
        return new PlatformPlanRequestRow(
                doc.getId(),
                doc.getShopId(),
                shopName,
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
