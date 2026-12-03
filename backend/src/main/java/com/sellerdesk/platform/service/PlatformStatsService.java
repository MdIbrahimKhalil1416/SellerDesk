package com.sellerdesk.platform.service;

import com.sellerdesk.common.config.CacheConfig;
import com.sellerdesk.platform.dto.PlatformStatsResponse;
import com.sellerdesk.platform.repository.PlatformStatsRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

/**
 * Cached platform-wide aggregate statistics (5-minute TTL, docs/modules/PLATFORM.md §6, §12).
 */
@Service
@RequiredArgsConstructor
public class PlatformStatsService {

    private final PlatformStatsRepository statsRepository;

    @Cacheable(cacheNames = CacheConfig.PLATFORM_STATS)
    public PlatformStatsResponse stats() {
        return statsRepository.compute();
    }
}
