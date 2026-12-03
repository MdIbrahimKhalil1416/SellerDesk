package com.sellerdesk.platform.repository;

import com.sellerdesk.auth.model.User;
import com.sellerdesk.common.error.ResourceNotFoundException;
import com.sellerdesk.common.security.TenantCriteria;
import com.sellerdesk.common.util.Normalize;
import com.sellerdesk.platform.dto.PlatformAuditLogResponse;
import com.sellerdesk.platform.dto.PlatformPlanRequestRow;
import com.sellerdesk.platform.dto.PlatformShopRow;
import com.sellerdesk.shop.model.Shop;
import com.sellerdesk.shop.model.ShopStatus;
import com.sellerdesk.subscription.model.Plan;
import com.sellerdesk.subscription.model.PlanRequest;
import com.sellerdesk.subscription.model.PlanRequestStatus;
import com.sellerdesk.subscription.model.Subscription;
import com.sellerdesk.subscription.model.SubscriptionUsage;
import com.sellerdesk.audit.model.AuditLog;
import com.sellerdesk.audit.model.AuditScope;
import com.sellerdesk.audit.service.AuditAction;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

/**
 * Deliberately cross-tenant queries for the {@code PLATFORM_ADMIN} operator only
 * (docs/modules/PLATFORM.md §2, §5). No other repository in the codebase may omit {@code shopId}.
 */
@Repository
@RequiredArgsConstructor
public class PlatformShopQueryRepository {

    private final MongoTemplate mongoTemplate;

    public record ShopPage(List<PlatformShopRow> content, long totalElements) {
    }

    public record PlanRequestPage(List<PlatformPlanRequestRow> content, long totalElements) {
    }

    public record AuditPage(List<PlatformAuditLogResponse> content, long totalElements) {
    }

    public record ShopOrderStats(long productCount, long orderCount, Instant lastOrderAt, long staffCount) {
    }

    public ShopPage listShops(ShopStatus status, Plan plan, String q, String currentDhakaPeriod, int page, int size) {
        List<Criteria> filters = new ArrayList<>();
        if (status != null) {
            filters.add(Criteria.where("status").is(status));
        }
        if (plan != null) {
            Query planQuery = new Query(Criteria.where("plan").is(plan));
            planQuery.fields().include("shopId");
            List<ObjectId> shopIdsForPlan = mongoTemplate.find(planQuery, Subscription.class).stream()
                    .map(Subscription::getShopId)
                    .filter(ObjectId::isValid)
                    .map(ObjectId::new)
                    .toList();
            if (shopIdsForPlan.isEmpty()) {
                return new ShopPage(List.of(), 0);
            }
            filters.add(Criteria.where("_id").in(shopIdsForPlan));
        }
        String cleanQ = Normalize.trimToNull(q);
        if (cleanQ != null) {
            String quoted = Pattern.quote(cleanQ);
            Query ownerMatch = new Query(Criteria.where("email").regex(quoted, "i").and("role").is("SHOP_OWNER"));
            ownerMatch.fields().include("shopId");
            List<ObjectId> matchingOwnerShopIds = mongoTemplate.find(ownerMatch, User.class).stream()
                    .map(User::getShopId)
                    .filter(ObjectId::isValid)
                    .map(ObjectId::new)
                    .toList();
            List<Criteria> or = new ArrayList<>();
            or.add(Criteria.where("name").regex(quoted, "i"));
            or.add(Criteria.where("phone").regex(quoted, "i"));
            if (!matchingOwnerShopIds.isEmpty()) {
                or.add(Criteria.where("_id").in(matchingOwnerShopIds));
            }
            filters.add(new Criteria().orOperator(or.toArray(Criteria[]::new)));
        }

        Query countQuery = new Query();
        if (!filters.isEmpty()) {
            countQuery.addCriteria(new Criteria().andOperator(filters.toArray(Criteria[]::new)));
        }
        long total = mongoTemplate.count(countQuery, Shop.class);
        if (total == 0) {
            return new ShopPage(List.of(), 0);
        }

        Query pageQuery = Query.of(countQuery)
                .with(Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("_id")))
                .skip((long) page * size)
                .limit(size);
        List<Shop> shops = mongoTemplate.find(pageQuery, Shop.class);

        List<ObjectId> shopObjectIds = shops.stream()
                .map(Shop::getId)
                .filter(ObjectId::isValid)
                .map(ObjectId::new)
                .toList();
        List<ObjectId> ownerObjectIds = shops.stream()
                .map(Shop::getOwnerUserId)
                .filter(ObjectId::isValid)
                .map(ObjectId::new)
                .toList();

        Map<String, String> ownerEmails = new HashMap<>();
        if (!ownerObjectIds.isEmpty()) {
            Query ownerQuery = new Query(Criteria.where("_id").in(ownerObjectIds));
            ownerQuery.fields().include("_id").include("email");
            mongoTemplate.find(ownerQuery, User.class)
                    .forEach(u -> ownerEmails.put(u.getId(), u.getEmail()));
        }

        Map<String, Plan> planByShop = new HashMap<>();
        if (!shopObjectIds.isEmpty()) {
            Query subQuery = new Query(Criteria.where("shopId").in(shopObjectIds));
            subQuery.fields().include("shopId").include("plan");
            mongoTemplate.find(subQuery, Subscription.class)
                    .forEach(s -> planByShop.put(s.getShopId(), s.getPlan()));
        }

        Map<String, Integer> ordersByShop = new HashMap<>();
        if (!shopObjectIds.isEmpty()) {
            Query usageQuery = new Query(Criteria.where("shopId").in(shopObjectIds).and("period").is(currentDhakaPeriod));
            usageQuery.fields().include("shopId").include("ordersCreated");
            mongoTemplate.find(usageQuery, SubscriptionUsage.class)
                    .forEach(u -> ordersByShop.put(u.getShopId(), u.getOrdersCreated()));
        }

        List<PlatformShopRow> rows = shops.stream()
                .map(s -> new PlatformShopRow(
                        s.getId(),
                        s.getName(),
                        ownerEmails.get(s.getOwnerUserId()),
                        s.getPhone(),
                        s.getStatus(),
                        planByShop.getOrDefault(s.getId(), Plan.FREE),
                        s.getCreatedAt(),
                        ordersByShop.getOrDefault(s.getId(), 0)))
                .toList();
        return new ShopPage(rows, total);
    }

    public Shop requireShop(String shopId) {
        if (!ObjectId.isValid(shopId)) {
            throw ResourceNotFoundException.of("Shop");
        }
        Shop shop = mongoTemplate.findById(new ObjectId(shopId), Shop.class);
        if (shop == null) {
            throw ResourceNotFoundException.of("Shop");
        }
        return shop;
    }

    public Optional<User> findOwner(String ownerUserId) {
        if (ownerUserId == null || !ObjectId.isValid(ownerUserId)) {
            return Optional.empty();
        }
        return Optional.ofNullable(mongoTemplate.findById(new ObjectId(ownerUserId), User.class));
    }

    public ShopOrderStats loadShopCounts(String shopId) {
        long productCount = mongoTemplate.count(new Query(TenantCriteria.of(shopId)), "products");
        long orderCount = mongoTemplate.count(new Query(TenantCriteria.of(shopId)), "orders");
        long staffCount = mongoTemplate.count(
                new Query(TenantCriteria.of(shopId).and("role").ne("SHOP_OWNER").and("status").is("ACTIVE")),
                "users");

        Query latestOrderQuery = new Query(TenantCriteria.of(shopId))
                .with(Sort.by(Sort.Order.desc("createdAt")))
                .limit(1);
        latestOrderQuery.fields().include("createdAt");
        Document latestOrder = mongoTemplate.findOne(latestOrderQuery, Document.class, "orders");
        Instant lastOrderAt = latestOrder != null && latestOrder.getDate("createdAt") != null
                ? latestOrder.getDate("createdAt").toInstant()
                : null;
        return new ShopOrderStats(productCount, orderCount, lastOrderAt, staffCount);
    }

    /** Marks the shop SUSPENDED (conditional on ACTIVE -> null if already suspended) and increments user tokenVersions. */
    public Optional<Shop> suspendIfActive(String shopId, String adminId, String reason, Instant now) {
        Query query = new Query(Criteria.where("_id").is(new ObjectId(shopId)).and("status").is(ShopStatus.ACTIVE));
        Update update = new Update()
                .set("status", ShopStatus.SUSPENDED)
                .set("suspendedAt", now)
                .set("suspendedBy", new ObjectId(adminId))
                .set("suspendReason", reason.trim())
                .set("updatedAt", now);
        Shop updated = mongoTemplate.findAndModify(query, update,
                FindAndModifyOptions.options().returnNew(true), Shop.class);
        return Optional.ofNullable(updated);
    }

    public List<String> revokeAllUsersInShop(String shopId, Instant now) {
        Query userIdsQuery = new Query(TenantCriteria.of(shopId));
        userIdsQuery.fields().include("_id");
        List<String> userIds = mongoTemplate.find(userIdsQuery, User.class).stream()
                .map(User::getId)
                .toList();
        mongoTemplate.updateMulti(
                new Query(TenantCriteria.of(shopId)),
                new Update().inc("tokenVersion", 1).inc("version", 1).set("updatedAt", now),
                User.class);
        return userIds;
    }

    public Optional<Shop> activateIfSuspended(String shopId, Instant now) {
        Query query = new Query(Criteria.where("_id").is(new ObjectId(shopId)).and("status").is(ShopStatus.SUSPENDED));
        Update update = new Update()
                .set("status", ShopStatus.ACTIVE)
                .unset("suspendedAt")
                .unset("suspendedBy")
                .unset("suspendReason")
                .set("updatedAt", now);
        Shop updated = mongoTemplate.findAndModify(query, update,
                FindAndModifyOptions.options().returnNew(true), Shop.class);
        return Optional.ofNullable(updated);
    }

    public PlanRequestPage listPlanRequests(PlanRequestStatus status, int page, int size) {
        Query query = new Query();
        if (status != null) {
            query.addCriteria(Criteria.where("status").is(status));
        }
        long total = mongoTemplate.count(query, PlanRequest.class);
        if (total == 0) {
            return new PlanRequestPage(List.of(), 0);
        }
        Query paged = Query.of(query)
                .with(Sort.by(Sort.Order.asc("createdAt"), Sort.Order.asc("_id")))
                .skip((long) page * size)
                .limit(size);
        List<PlanRequest> requests = mongoTemplate.find(paged, PlanRequest.class);

        Set<ObjectId> shopIds = new HashSet<>();
        for (PlanRequest req : requests) {
            if (ObjectId.isValid(req.getShopId())) {
                shopIds.add(new ObjectId(req.getShopId()));
            }
        }
        Map<String, String> shopNames = new HashMap<>();
        if (!shopIds.isEmpty()) {
            Query shopQuery = new Query(Criteria.where("_id").in(shopIds));
            shopQuery.fields().include("_id").include("name");
            mongoTemplate.find(shopQuery, Shop.class)
                    .forEach(s -> shopNames.put(s.getId(), s.getName()));
        }
        List<PlatformPlanRequestRow> rows = requests.stream()
                .map(r -> PlatformPlanRequestRow.from(r, shopNames.getOrDefault(r.getShopId(), "Unknown shop")))
                .toList();
        return new PlanRequestPage(rows, total);
    }

    public Optional<PlanRequest> findPlanRequestById(String id) {
        if (!ObjectId.isValid(id)) {
            return Optional.empty();
        }
        return Optional.ofNullable(mongoTemplate.findById(new ObjectId(id), PlanRequest.class));
    }

    public String findShopName(String shopId) {
        if (shopId == null || !ObjectId.isValid(shopId)) {
            return null;
        }
        Query q = new Query(Criteria.where("_id").is(new ObjectId(shopId)));
        q.fields().include("name");
        Shop shop = mongoTemplate.findOne(q, Shop.class);
        return shop != null ? shop.getName() : null;
    }

    public AuditPage searchAuditLogs(String shopId, AuditScope scope, AuditAction action,
                                     Instant start, Instant end, int page, int size) {
        if (shopId != null && !ObjectId.isValid(shopId)) {
            return new AuditPage(List.of(), 0);
        }
        Criteria criteria = Criteria.where("createdAt").gte(start).lt(end);
        if (shopId != null) {
            criteria.and("shopId").is(new ObjectId(shopId));
        }
        if (scope != null) {
            criteria.and("scope").is(scope);
        }
        if (action != null) {
            criteria.and("action").is(action);
        }
        Query query = new Query(criteria);
        long total = mongoTemplate.count(query, AuditLog.class);
        if (total == 0) {
            return new AuditPage(List.of(), 0);
        }
        Query paged = Query.of(query)
                .with(Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("_id")))
                .skip((long) page * size)
                .limit(size);
        List<PlatformAuditLogResponse> rows = mongoTemplate.find(paged, AuditLog.class).stream()
                .map(PlatformAuditLogResponse::from)
                .toList();
        return new AuditPage(rows, total);
    }
}
