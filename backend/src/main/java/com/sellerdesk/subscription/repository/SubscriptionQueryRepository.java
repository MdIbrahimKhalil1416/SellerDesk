package com.sellerdesk.subscription.repository;

import com.sellerdesk.common.security.TenantCriteria;
import com.sellerdesk.subscription.model.Plan;
import com.sellerdesk.subscription.model.SubscriptionUsage;
import java.time.Instant;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

/**
 * Hand-written MongoDB queries for subscription usage metering, live limit counts, and the
 * scheduled expiry sweep (docs/modules/SUBSCRIPTION.md §4–§6).
 */
@Repository
@RequiredArgsConstructor
public class SubscriptionQueryRepository {

    public record ExpiredStub(String id, String shopId) {
    }

    private final MongoTemplate mongoTemplate;

    /**
     * Ensures the {@code {shopId, period}} usage document exists (must be called before opening a
     * transaction, or safely outside one). Concurrent first-of-month inserts hit the unique index;
     * the loser ignores {@link DuplicateKeyException}.
     */
    public void ensureUsageDocument(String shopId, String period, Instant expiresAt) {
        Query exists = new Query(TenantCriteria.of(shopId).and("period").is(period));
        if (mongoTemplate.exists(exists, SubscriptionUsage.class)) {
            return;
        }
        SubscriptionUsage doc = new SubscriptionUsage();
        doc.setShopId(shopId);
        doc.setPeriod(period);
        doc.setOrdersCreated(0);
        doc.setExpiresAt(expiresAt);
        try {
            mongoTemplate.insert(doc);
        } catch (DuplicateKeyException ignored) {
            // Another request created this month's zero-counter row first.
        }
    }

    /** Inserts the usage row inside the active context/transaction when no row exists yet. */
    public SubscriptionUsage insertInitialUsage(String shopId, String period, int initialCount, Instant expiresAt) {
        SubscriptionUsage doc = new SubscriptionUsage();
        doc.setShopId(shopId);
        doc.setPeriod(period);
        doc.setOrdersCreated(initialCount);
        doc.setExpiresAt(expiresAt);
        return mongoTemplate.insert(doc);
    }

    /**
     * Atomically increments {@code ordersCreated} for {@code {shopId, period}} when below
     * {@code limit} (or unconditionally when {@code limit < 0}). Runs inside the caller's
     * transaction so a failed order rolls back the increment.
     */
    public Optional<SubscriptionUsage> incrementOrderUsageIfBelow(String shopId, String period, int limit) {
        Criteria criteria = TenantCriteria.of(shopId).and("period").is(period);
        if (limit >= 0) {
            criteria = criteria.and("ordersCreated").lt(limit);
        }
        SubscriptionUsage updated = mongoTemplate.findAndModify(
                new Query(criteria),
                new Update().inc("ordersCreated", 1),
                FindAndModifyOptions.options().returnNew(true),
                SubscriptionUsage.class);
        return Optional.ofNullable(updated);
    }

    public int countActiveProducts(String shopId) {
        long count = mongoTemplate.count(
                new Query(TenantCriteria.of(shopId).and("status").ne("ARCHIVED")),
                "products");
        return Math.toIntExact(count);
    }

    public int countStaffUsers(String shopId, Instant now) {
        long activeStaff = mongoTemplate.count(
                new Query(TenantCriteria.of(shopId)
                        .and("role").ne("SHOP_OWNER")
                        .and("status").is("ACTIVE")),
                "users");
        long activeInvites = mongoTemplate.count(
                new Query(TenantCriteria.of(shopId)
                        .and("status").is("PENDING")
                        .and("expiresAt").gt(Date.from(now))),
                "staff_invitations");
        return Math.toIntExact(activeStaff + activeInvites);
    }

    /**
     * Documented cross-tenant scheduler lookup (docs/modules/SUBSCRIPTION.md §4.1): returns only
     * {@code {id, shopId}} pairs for paid plans whose period has ended.
     */
    public List<ExpiredStub> findExpiredPaidStubs(Instant now) {
        Query query = new Query(Criteria.where("plan").ne(Plan.FREE.name())
                .and("currentPeriodEnd").lte(Date.from(now)));
        query.fields().include("_id").include("shopId");
        return mongoTemplate.find(query, Document.class, "subscriptions").stream()
                .map(doc -> new ExpiredStub(idString(doc.get("_id")), idString(doc.get("shopId"))))
                .toList();
    }

    /** Documented startup migration lookup: shop ids that do not yet have a subscription doc. */
    public List<String> findShopIdsWithoutSubscription() {
        Query shopQuery = new Query();
        shopQuery.fields().include("_id");
        List<String> allShops = mongoTemplate.find(shopQuery, Document.class, "shops").stream()
                .map(doc -> idString(doc.get("_id")))
                .toList();

        Query subQuery = new Query();
        subQuery.fields().include("shopId");
        Set<String> covered = new HashSet<>();
        mongoTemplate.find(subQuery, Document.class, "subscriptions").forEach(doc -> {
            String sid = idString(doc.get("shopId"));
            if (sid != null) {
                covered.add(sid);
            }
        });
        return allShops.stream().filter(id -> !covered.contains(id)).toList();
    }

    private static String idString(Object val) {
        if (val instanceof ObjectId oid) {
            return oid.toHexString();
        }
        return val != null ? val.toString() : null;
    }
}
