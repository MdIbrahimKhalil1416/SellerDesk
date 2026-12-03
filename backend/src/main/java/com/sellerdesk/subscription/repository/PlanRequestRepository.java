package com.sellerdesk.subscription.repository;

import com.sellerdesk.subscription.model.PlanRequest;
import com.sellerdesk.subscription.model.PlanRequestStatus;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.Repository;

/**
 * Tenant-scoped plan upgrade request repository (docs/modules/SUBSCRIPTION.md §4.3).
 */
public interface PlanRequestRepository extends Repository<PlanRequest, String> {

    Optional<PlanRequest> findByIdAndShopId(String id, String shopId);

    Optional<PlanRequest> findByShopIdAndRequestId(String shopId, String requestId);

    Optional<PlanRequest> findFirstByShopIdAndStatusOrderByCreatedAtDesc(String shopId, PlanRequestStatus status);

    boolean existsByShopIdAndStatus(String shopId, PlanRequestStatus status);

    Page<PlanRequest> findByShopIdOrderByCreatedAtDesc(String shopId, Pageable pageable);

    PlanRequest insert(PlanRequest request);

    PlanRequest save(PlanRequest request);
}
