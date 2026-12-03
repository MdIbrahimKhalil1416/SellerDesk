package com.sellerdesk.subscription.repository;

import com.sellerdesk.subscription.model.Subscription;
import java.util.Optional;
import org.springframework.data.repository.Repository;

/**
 * Tenant-scoped subscription repository. Every lookup starts with {@code shopId}.
 */
public interface SubscriptionRepository extends Repository<Subscription, String> {

    Optional<Subscription> findByShopId(String shopId);

    Optional<Subscription> findByIdAndShopId(String id, String shopId);

    Subscription insert(Subscription subscription);

    Subscription save(Subscription subscription);
}
