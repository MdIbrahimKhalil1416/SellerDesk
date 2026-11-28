package com.sellerdesk.returns.repository;

import com.sellerdesk.returns.model.ReturnRecord;
import java.util.List;
import java.util.Optional;
import org.springframework.data.repository.Repository;

/**
 * Simple return queries. Every method takes {@code shopId} (docs/SECURITY.md §4, layer 3).
 *
 * <p>Extends {@link Repository}, not {@code MongoRepository}: no inherited {@code findById} /
 * {@code findAll} that would ignore the tenant, and no delete (returns are closed, never deleted).
 * {@link #insert} is only for creating; later changes are conditional updates in
 * {@link ReturnQueryRepository}.
 */
public interface ReturnRepository extends Repository<ReturnRecord, String> {

    Optional<ReturnRecord> findByIdAndShopId(String id, String shopId);

    Optional<ReturnRecord> findByShopIdAndRequestId(String shopId, String requestId);

    boolean existsByShopIdAndShipmentId(String shopId, String shipmentId);

    List<ReturnRecord> findByShopIdAndOrderIdOrderByCreatedAtDesc(String shopId, String orderId);

    /** Fails with {@code DuplicateKeyException} on a repeated {@code requestId} or {@code shipmentId}. */
    ReturnRecord insert(ReturnRecord record);
}
