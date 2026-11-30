package com.sellerdesk.returns.service;

import com.sellerdesk.common.security.CurrentUser;
import com.sellerdesk.common.security.Permission;
import com.sellerdesk.returns.dto.ReturnResponse;
import com.sellerdesk.returns.dto.ReturnSummary;
import com.sellerdesk.returns.model.ReturnItem;
import com.sellerdesk.returns.model.ReturnRecord;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Return entity → response DTO. Controllers never see the entity (docs/ARCHITECTURE.md §2). */
@Component
@RequiredArgsConstructor
public class ReturnMapper {

    private final CurrentUser currentUser;

    public ReturnResponse toResponse(ReturnRecord r) {
        boolean showCost = currentUser.hasPermission(Permission.REPORT_VIEW);
        List<ReturnResponse.Item> items = r.getItems().stream()
                .map(i -> new ReturnResponse.Item(i.getProductId(), i.getVariantId(), i.getSku(), i.getProductName(),
                        i.getVariantName(), i.getUnitPrice(), i.getExpectedQuantity(), i.getRestockableQuantity(),
                        i.getDamagedQuantity(), i.getMissingQuantity(), showCost ? i.getUnitCost() : null))
                .toList();
        long damagedValue = r.getItems().stream()
                .mapToLong(i -> i.getDamagedQuantity() == null ? 0 : i.getDamagedQuantity() * i.getUnitPrice())
                .sum();
        return new ReturnResponse(r.getId(), r.getOrderId(), r.getOrderNumber(),
                new ReturnResponse.Customer(r.getCustomerId(), r.getCustomerName(), r.getCustomerPhone()),
                r.getShipmentId(), r.getKind(), r.getSource(), r.getStatus(), r.getReason(), items,
                r.getReturnShippingLoss(), damagedValue, r.getNotes(), allowedActions(r),
                actor(r.getCreatedBy(), r.getCreatedByName()), actor(r.getReceivedBy(), r.getReceivedByName()),
                r.getReceivedAt(), actor(r.getClosedBy(), r.getClosedByName()), r.getClosedAt(),
                r.getVersion() == null ? 0 : r.getVersion(), r.getCreatedAt(), r.getUpdatedAt());
    }

    public static ReturnSummary toSummary(ReturnRecord r) {
        int units = r.getItems().stream().mapToInt(ReturnItem::getExpectedQuantity).sum();
        return new ReturnSummary(r.getId(), r.getOrderId(), r.getOrderNumber(), r.getCustomerName(),
                r.getCustomerPhone(), r.getKind(), r.getSource(), r.getStatus(), r.getReason(), units,
                r.getReturnShippingLoss(), r.getCreatedAt(), r.getReceivedAt());
    }

    List<ReturnResponse.Action> allowedActions(ReturnRecord r) {
        List<ReturnResponse.Action> actions = new ArrayList<>();
        if (!currentUser.hasPermission(Permission.RETURN_MANAGE)) {
            return actions;
        }
        if (ReturnRules.canReceive(r.getStatus())) {
            actions.add(ReturnResponse.Action.RECEIVE);
        }
        if (ReturnRules.canClose(r.getStatus())) {
            actions.add(ReturnResponse.Action.CLOSE);
        }
        if (ReturnRules.canEdit(r.getStatus())) {
            actions.add(ReturnResponse.Action.EDIT);
        }
        return actions;
    }

    private static ReturnResponse.Actor actor(String id, String name) {
        return id == null ? null : new ReturnResponse.Actor(id, name);
    }
}
