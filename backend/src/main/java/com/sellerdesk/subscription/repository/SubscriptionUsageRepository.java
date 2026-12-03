package com.sellerdesk.subscription.repository;

import com.sellerdesk.subscription.model.SubscriptionUsage;
import java.util.Optional;
import org.springframework.data.repository.Repository;

/**
 * Monthly order usage counters per shop (docs/modules/SUBSCRIPTION.md §4.2).
 */
public interface SubscriptionUsageRepository extends Repository<SubscriptionUsage, String> {

    Optional<SubscriptionUsage> findByShopIdAndPeriod(String shopId, String period);
}
