package com.sellerdesk.courier.service;

import com.sellerdesk.common.security.CurrentUser;
import com.sellerdesk.courier.model.Shipment;
import com.sellerdesk.courier.model.ShipmentStatus;
import com.sellerdesk.courier.repository.ShipmentRepository;
import com.sellerdesk.courier.repository.ShipmentRoutingRepository;
import com.sellerdesk.courier.repository.ShipmentRoutingRepository.ShipmentRoute;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.bson.types.ObjectId;
import org.springframework.stereotype.Component;

/**
 * What other modules (returns) may read about shipments. The shipment entity never leaves the
 * {@code courier} module. The shop always comes from {@link CurrentUser}, except in
 * {@link #returnedSince}, which only routes (ids) for a background job.
 */
@Component
@RequiredArgsConstructor
public class ShipmentReads {

    /** @param returnFee poisha, the courier's return charge; {@code null} if unknown or not returned */
    public record ShipmentFacts(String shipmentId, String orderId, ShipmentStatus status, boolean active,
                                Long returnFee, String providerName) {
    }

    private final ShipmentRepository repository;
    private final ShipmentRoutingRepository routing;
    private final CurrentUser currentUser;

    /** A shipment of the current shop; empty if unknown, malformed or of another shop. */
    public Optional<ShipmentFacts> find(String shipmentId) {
        if (shipmentId == null || !ObjectId.isValid(shipmentId)) {
            return Optional.empty();
        }
        return repository.findByIdAndShopId(shipmentId, currentUser.shopId()).map(ShipmentReads::facts);
    }

    /** The newest booking of an order of the current shop, if any. */
    public Optional<ShipmentFacts> latestForOrder(String orderId) {
        return repository.findByShopIdAndOrderIdOrderByCreatedAtDesc(currentUser.shopId(), orderId).stream()
                .findFirst().map(ShipmentReads::facts);
    }

    /** Cross-shop routing for the returns sweep: ids only. */
    public List<ShipmentRoute> returnedSince(Instant since, int skip, int limit) {
        return routing.returnedSince(since, skip, limit);
    }

    private static ShipmentFacts facts(Shipment s) {
        return new ShipmentFacts(s.getId(), s.getOrderId(), s.getStatus(), s.isActive(), s.effectiveReturnFee(),
                s.getProvider().displayName());
    }
}
