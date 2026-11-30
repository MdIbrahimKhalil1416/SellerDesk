package com.sellerdesk.profit.service;

import com.sellerdesk.expense.service.ExpenseChangedEvent;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * A per-shop counter that is part of every profit cache key (docs/modules/PROFIT.md §6.3).
 *
 * <p>Why: after an expense is recorded, the seller opens the profit page and must see it at once.
 * Caffeine cannot cheaply delete "every key of shop S", so instead the shop's counter goes up by one:
 * every later read builds a new key and misses the cache, and the old entries simply expire after
 * 2 minutes. Other shops keep their counters and their cached numbers.
 *
 * <p>In memory, per instance (one instance today, docs/DEPLOYMENT.md).
 */
@Component
public class ProfitCacheGenerations {

    private final ConcurrentHashMap<String, AtomicLong> generations = new ConcurrentHashMap<>();

    public long current(String shopId) {
        AtomicLong g = generations.get(shopId);
        return g == null ? 0 : g.get();
    }

    public void bump(String shopId) {
        generations.computeIfAbsent(shopId, k -> new AtomicLong()).incrementAndGet();
    }

    /** Expense writes are single-document writes outside transactions: the event comes after the write. */
    @EventListener
    public void onExpenseChanged(ExpenseChangedEvent event) {
        bump(event.shopId());
    }
}
