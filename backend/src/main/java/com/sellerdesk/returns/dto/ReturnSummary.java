package com.sellerdesk.returns.dto;

import com.sellerdesk.returns.model.ReturnKind;
import com.sellerdesk.returns.model.ReturnReason;
import com.sellerdesk.returns.model.ReturnSource;
import com.sellerdesk.returns.model.ReturnStatus;
import java.time.Instant;

/**
 * A row of the return list.
 *
 * @param units Σ expected units
 */
public record ReturnSummary(String id, String orderId, String orderNumber, String customerName, String customerPhone,
                            ReturnKind kind, ReturnSource source, ReturnStatus status, ReturnReason reason, int units,
                            Long returnShippingLoss, Instant createdAt, Instant receivedAt) {
}
