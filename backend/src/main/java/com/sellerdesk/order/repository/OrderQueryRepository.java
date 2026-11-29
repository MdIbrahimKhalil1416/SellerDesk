package com.sellerdesk.order.repository;

import com.sellerdesk.common.security.TenantCriteria;
import com.sellerdesk.order.model.Order;
import com.sellerdesk.order.model.OrderSource;
import com.sellerdesk.order.model.OrderStatus;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.bson.types.ObjectId;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

/**
 * Targeted writes to one order, and the order list.
 *
 * <p>Why not {@code save(order)}: a save writes the whole document it loaded. Two people working on
 * the same order (one confirms, one edits the note) would overwrite each other. Instead, every
 * write says <b>what it expects</b> (the status, and for edits also the version) in its filter. If
 * someone else changed the order in between, the filter matches nothing and the caller decides.
 */
@Repository
@RequiredArgsConstructor
public class OrderQueryRepository {

    private final MongoTemplate mongoTemplate;

    /**
     * Applies {@code update} (plus {@code version + 1}) only if the order is still in
     * {@code expectedStatus} and, when given, still has {@code expectedVersion}.
     *
     * @return true if the order matched and was changed
     */
    public boolean updateIf(String shopId, String orderId, OrderStatus expectedStatus, Long expectedVersion,
                            Update update) {
        Criteria criteria = TenantCriteria.of(shopId).and("_id").is(new ObjectId(orderId)).and("status").is(expectedStatus);
        if (expectedVersion != null) {
            criteria = criteria.and("version").is(expectedVersion);
        }
        update.inc("version", 1);
        return mongoTemplate.updateFirst(new Query(criteria), update, Order.class).getMatchedCount() == 1;
    }

    // ==== Returns (docs/modules/RETURNS.md §5) =============================================

    /**
     * Takes {@code quantity} units of one item for a return: {@code $inc returnableQuantity −q}
     * <b>only if</b> at least {@code q} are still returnable. Check and change are one operation, so
     * two parallel returns can never together take more than was sold (same idea as
     * {@code stock.available}). An old order without the field gets it first ({@code = quantity}).
     *
     * @param itemQuantity the item's ordered quantity (used only for an old order without the field)
     * @return false if fewer than {@code quantity} units are left
     */
    public boolean claimReturnable(String shopId, String orderId, String variantId, int itemQuantity, int quantity) {
        ObjectId id = new ObjectId(orderId);
        ObjectId variant = new ObjectId(variantId);
        mongoTemplate.updateFirst(new Query(TenantCriteria.of(shopId).and("_id").is(id)
                        .and("items").elemMatch(Criteria.where("variantId").is(variant).and("returnableQuantity").exists(false))),
                new Update().set("items.$.returnableQuantity", itemQuantity), Order.class);
        Query query = new Query(TenantCriteria.of(shopId).and("_id").is(id)
                .and("items").elemMatch(Criteria.where("variantId").is(variant).and("returnableQuantity").gte(quantity)));
        Update update = new Update().inc("items.$.returnableQuantity", -quantity).inc("version", 1);
        return mongoTemplate.updateFirst(query, update, Order.class).getMatchedCount() == 1;
    }

    // ==== Notifications =================================================================

    /** PENDING orders created in {@code [after, before)}, oldest first (index shopId_status_createdAt_id). */
    public List<Order> pendingCreatedBetween(String shopId, Instant after, Instant before, int limit) {
        Query query = new Query(TenantCriteria.of(shopId).and("status").is(OrderStatus.PENDING.name())
                .and("createdAt").gte(Date.from(after)).lt(Date.from(before)))
                .with(Sort.by(Sort.Order.asc("createdAt"), Sort.Order.asc("_id"))).limit(limit);
        query.fields().include("orderNumber", "orderNumberPrefix", "customer.name", "createdAt");
        return mongoTemplate.find(query, Order.class);
    }

    public long countCreated(String shopId, Instant from, Instant to) {
        return mongoTemplate.count(new Query(TenantCriteria.of(shopId).and("createdAt").gte(Date.from(from)).lt(Date.from(to))),
                Order.class);
    }

    /** Orders whose history has a change to {@code status} in {@code [from, to)}. */
    public long countReached(String shopId, OrderStatus status, Instant from, Instant to) {
        return mongoTemplate.count(new Query(TenantCriteria.of(shopId).and("statusHistory").elemMatch(
                Criteria.where("to").is(status.name()).and("at").gte(Date.from(from)).lt(Date.from(to)))), Order.class);
    }

    // ==== List ===========================================================================

    /**
     * Filters of the order list; {@code null} / empty means "no filter".
     *
     * @param statuses    any of these statuses
     * @param from        {@code createdAt >= from}
     * @param toExclusive {@code createdAt < toExclusive}
     * @param orderNumber exact number (unique per shop)
     * @param phone       exact {@code customer.phone}, normalized {@code 01XXXXXXXXX}
     */
    public record ListFilter(Set<OrderStatus> statuses, OrderSource source, Instant from, Instant toExclusive,
                             Long orderNumber, String phone, boolean ascending, int page, int size) {
    }

    public record ListResult(List<Order> content, long totalElements) {
    }

    /**
     * One page of the shop's orders, sorted by {@code createdAt} then {@code _id}. Only the fields
     * of the list row are loaded.
     */
    public ListResult list(String shopId, ListFilter filter) {
        Query query = listQuery(shopId, filter);
        long total = mongoTemplate.count(Query.of(query).skip(0).limit(0), Order.class);
        query.fields().include("orderNumber", "orderNumberPrefix", "status", "source", "customerId", "customer",
                "items.quantity", "total", "codAmount", "createdAt");
        return new ListResult(mongoTemplate.find(query, Order.class), total);
    }

    /**
     * The list query: filter, sort and page. Public so a test can ask MongoDB how it runs it
     * ({@code explain}) and prove it uses an index starting with {@code shopId}.
     *
     * <p>Every value is already in its stored BSON type (ObjectId, String, Date), so the query can
     * also be sent to the raw collection unchanged.
     */
    public Query listQuery(String shopId, ListFilter f) {
        Criteria criteria = TenantCriteria.of(shopId);
        if (f.orderNumber() != null) {
            criteria = criteria.and("orderNumber").is(f.orderNumber());
        }
        if (f.phone() != null) {
            criteria = criteria.and("customer.phone").is(f.phone());
        }
        if (f.statuses() != null && !f.statuses().isEmpty()) {
            criteria = criteria.and("status").in(f.statuses().stream().map(Enum::name).sorted().toList());
        }
        if (f.source() != null) {
            criteria = criteria.and("source").is(f.source().name());
        }
        if (f.from() != null || f.toExclusive() != null) {
            Criteria created = criteria.and("createdAt");
            if (f.from() != null) {
                created = created.gte(Date.from(f.from()));
            }
            if (f.toExclusive() != null) {
                created = created.lt(Date.from(f.toExclusive()));
            }
            criteria = created;
        }
        Sort.Direction direction = f.ascending() ? Sort.Direction.ASC : Sort.Direction.DESC;
        return new Query(criteria)
                .with(Sort.by(direction, "createdAt").and(Sort.by(direction, "_id")))
                .skip((long) f.page() * f.size())
                .limit(f.size());
    }
}
