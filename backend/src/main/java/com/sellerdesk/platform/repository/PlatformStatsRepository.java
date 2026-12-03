package com.sellerdesk.platform.repository;

import com.sellerdesk.common.error.BusinessRuleException;
import com.sellerdesk.order.service.OrderRules;
import com.sellerdesk.platform.dto.PlatformStatsResponse;
import com.sellerdesk.shop.model.Shop;
import com.sellerdesk.shop.model.ShopStatus;
import com.sellerdesk.subscription.model.Plan;
import com.sellerdesk.subscription.model.PlanRequest;
import com.sellerdesk.subscription.model.PlanRequestStatus;
import com.sellerdesk.subscription.model.Subscription;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.EnumMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Repository;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;

/**
 * Platform-wide aggregate metrics query (docs/modules/PLATFORM.md §6, §8).
 * Bounded by {@code maxTimeMS(5000)} and mapped to {@code 503 PLATFORM_STATS_TIMEOUT} on timeout.
 */
@Repository
@RequiredArgsConstructor
public class PlatformStatsRepository {

    private static final long TIMEOUT_MS = 5_000L;

    private final MongoTemplate mongoTemplate;
    private final Clock clock;

    public PlatformStatsResponse compute() {
        try {
            Instant now = Instant.now(clock);
            LocalDate todayDhaka = LocalDate.now(clock.withZone(OrderRules.SHOP_ZONE));
            Instant startOfToday = todayDhaka.atStartOfDay(OrderRules.SHOP_ZONE).toInstant();
            Instant startOfMonth = YearMonth.from(todayDhaka).atDay(1).atStartOfDay(OrderRules.SHOP_ZONE).toInstant();
            Instant thirtyDaysAgo = now.minus(30, ChronoUnit.DAYS);

            long totalShops = count(new Query(), Shop.class);
            long activeShops = count(new Query(Criteria.where("status").is(ShopStatus.ACTIVE)), Shop.class);
            long suspendedShops = count(new Query(Criteria.where("status").is(ShopStatus.SUSPENDED)), Shop.class);

            Map<Plan, Long> plans = new EnumMap<>(Plan.class);
            for (Plan plan : Plan.values()) {
                plans.put(plan, count(new Query(Criteria.where("plan").is(plan)), Subscription.class));
            }

            long ordersThisMonth = countCollection(
                    new Query(Criteria.where("createdAt").gte(Date.from(startOfMonth))), "orders");
            long ordersToday = countCollection(
                    new Query(Criteria.where("createdAt").gte(Date.from(startOfToday))), "orders");
            long newShopsLast30Days = count(
                    new Query(Criteria.where("createdAt").gte(Date.from(thirtyDaysAgo))), Shop.class);
            long pendingPlanRequests = count(
                    new Query(Criteria.where("status").is(PlanRequestStatus.PENDING_APPROVAL)), PlanRequest.class);

            return new PlatformStatsResponse(
                    new PlatformStatsResponse.ShopCounts(totalShops, activeShops, suspendedShops),
                    plans,
                    ordersThisMonth,
                    ordersToday,
                    newShopsLast30Days,
                    pendingPlanRequests,
                    now);
        } catch (DataAccessException e) {
            if (isTimeout(e)) {
                throw new BusinessRuleException(HttpStatus.SERVICE_UNAVAILABLE, "PLATFORM_STATS_TIMEOUT",
                        "Platform statistics query timed out. Please try again.");
            }
            throw e;
        }
    }

    private long count(Query query, Class<?> entityClass) {
        query.maxTime(Duration.ofMillis(TIMEOUT_MS));
        return mongoTemplate.count(query, entityClass);
    }

    private long countCollection(Query query, String collectionName) {
        query.maxTime(Duration.ofMillis(TIMEOUT_MS));
        return mongoTemplate.count(query, collectionName);
    }

    private static boolean isTimeout(Throwable t) {
        while (t != null) {
            String msg = t.getMessage();
            if (t.getClass().getSimpleName().contains("Timeout")
                    || (msg != null && (msg.contains("MaxTimeMSExpired") || msg.contains("timed out")))) {
                return true;
            }
            t = t.getCause();
        }
        return false;
    }
}
