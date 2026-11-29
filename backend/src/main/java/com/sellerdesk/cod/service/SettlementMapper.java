package com.sellerdesk.cod.service;

import com.sellerdesk.cod.dto.CodResponses;
import com.sellerdesk.cod.model.Settlement;
import com.sellerdesk.cod.model.SettlementItem;
import com.sellerdesk.cod.model.SettlementStatus;
import com.sellerdesk.common.security.CurrentUser;
import com.sellerdesk.common.security.Permission;
import com.sellerdesk.courier.service.CodShipments;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Entities → response DTOs. Controllers never see the entity (docs/ARCHITECTURE.md §2). */
@Component
@RequiredArgsConstructor
public class SettlementMapper {

    private final CurrentUser currentUser;

    public CodResponses.Settlement toResponse(Settlement s) {
        List<SettlementItem> items = s.getStatus() == SettlementStatus.VOID && s.getVoidedItems() != null
                ? s.getVoidedItems() : s.getItems();
        return new CodResponses.Settlement(s.getId(), s.displayNumber(), s.getProvider(), s.getPeriodFrom(), s.getPeriodTo(),
                s.getProviderReference(), items.stream().map(SettlementMapper::toItem).toList(), s.getExpectedAmount(),
                s.getReceivedAmount(), s.getDifference(), s.getStatus(), s.getDisputeReason(), s.getVoidReason(),
                s.getNotes(),
                s.getPayments().stream().map(p -> new CodResponses.PaymentResponse(p.amount(), p.receivedAt(), p.method(),
                        p.reference(), new CodResponses.Actor(p.recordedBy(), p.recordedByName()), p.recordedAt())).toList(),
                allowedActions(s), new CodResponses.Actor(s.getCreatedBy(), s.getCreatedByName()), s.getReceivedAt(),
                s.getVersion() == null ? 0 : s.getVersion(), s.getCreatedAt(), s.getUpdatedAt());
    }

    public static CodResponses.SettlementSummary toSummary(Settlement s) {
        return new CodResponses.SettlementSummary(s.getId(), s.displayNumber(), s.getProvider(), s.getPeriodFrom(),
                s.getPeriodTo(), s.getItemCount(), s.getExpectedAmount(), s.getReceivedAmount(), s.getDifference(),
                s.getStatus(), s.getCreatedAt());
    }

    public static CodResponses.CodShipment toShipment(CodShipments.Row r) {
        return new CodResponses.CodShipment(r.shipmentId(), r.orderId(), r.orderNumber(), r.trackingCode(), r.provider(),
                r.outcome(), r.codAmount(), r.collectedAmount(), r.codMismatch(), r.courierCharge(), r.codFee(),
                r.returnFee(), r.expectedPayout(), r.finishedAt(), r.settlementId());
    }

    /** What the current user may do now: needs COD_MANAGE, and the status must allow it. */
    List<CodResponses.Action> allowedActions(Settlement s) {
        List<CodResponses.Action> actions = new ArrayList<>();
        if (!currentUser.hasPermission(Permission.COD_MANAGE)) {
            return actions;
        }
        SettlementStatus status = s.getStatus();
        if (SettlementRules.acceptsPayments(status)) {
            actions.add(CodResponses.Action.RECORD_PAYMENT);
        }
        if (SettlementRules.canDispute(status)) {
            actions.add(CodResponses.Action.DISPUTE);
        }
        if (status == SettlementStatus.DISPUTED) {
            actions.add(CodResponses.Action.RESOLVE);
        }
        if (SettlementRules.canVoid(s)) {
            actions.add(CodResponses.Action.VOID);
        }
        return actions;
    }

    private static CodResponses.Item toItem(SettlementItem i) {
        return new CodResponses.Item(i.shipmentId(), i.orderId(), i.orderNumber(), i.trackingCode(), i.outcome(),
                i.codAmount(), i.collectedAmount(), i.courierCharge(), i.codFee(), i.returnFee(), i.expectedPayout(),
                i.finishedAt());
    }
}
