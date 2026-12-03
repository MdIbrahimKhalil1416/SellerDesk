package com.sellerdesk.auth.service;

import com.sellerdesk.common.config.CacheConfig;
import com.sellerdesk.shop.model.ShopStatus;
import com.sellerdesk.shop.repository.ShopRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

/**
 * Caches shop suspension state for up to 30 s so every authenticated request can reject
 * suspended shops without hitting MongoDB on every call (docs/modules/PLATFORM.md §4).
 */
@Service
@RequiredArgsConstructor
public class ShopStatusCache {

    private final ShopRepository shopRepository;

    @Cacheable(cacheNames = CacheConfig.SHOP_STATUS, key = "#shopId")
    public boolean isSuspended(String shopId) {
        if (shopId == null || shopId.isBlank()) {
            return false;
        }
        return shopRepository.findById(shopId)
                .map(s -> s.getStatus() == ShopStatus.SUSPENDED)
                .orElse(false);
    }

    @CacheEvict(cacheNames = CacheConfig.SHOP_STATUS, key = "#shopId")
    public void evict(String shopId) {
        // Evicted by annotation.
    }
}
