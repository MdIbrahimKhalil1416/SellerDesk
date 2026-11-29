package com.sellerdesk.cod.repository;

import com.sellerdesk.cod.model.Settlement;
import java.util.Optional;
import org.springframework.data.repository.Repository;

/**
 * Simple settlement queries. Every method takes {@code shopId} (docs/SECURITY.md §4, layer 3).
 * No inherited {@code findById} / {@code findAll}, no delete (settlements are voided, never removed).
 */
public interface SettlementRepository extends Repository<Settlement, String> {

    Optional<Settlement> findByIdAndShopId(String id, String shopId);

    Optional<Settlement> findByShopIdAndRequestId(String shopId, String requestId);

    /** Create only. {@code DuplicateKeyException} on a repeated number, requestId or shipment. */
    Settlement insert(Settlement settlement);
}
