package com.sellerdesk.order.service;

import com.sellerdesk.common.security.TenantCriteria;
import com.sellerdesk.customer.service.CustomerOrderRiskLookup;
import com.sellerdesk.order.model.Order;
import com.sellerdesk.order.model.OrderStatus;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.bson.types.ObjectId;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

/**
 * Computes open-order count and latest recent return date for a single customer within one shop
 * using {@code TenantCriteria} and indexed queries (docs/modules/RISK.md §4.3).
 */
@Component
@RequiredArgsConstructor
public class OrderRiskLookup implements CustomerOrderRiskLookup {

    private static final List<OrderStatus> OPEN_STATUSES = List.of(
            OrderStatus.PENDING, OrderStatus.CONFIRMED, OrderStatus.PACKED, OrderStatus.SHIPPED);

    private final MongoTemplate mongoTemplate;

    @Override
    public Signals countSignals(String shopId, String customerId, Instant returnedSince) {
        if (customerId == null || !ObjectId.isValid(customerId)) {
            return Signals.EMPTY;
        }
        ObjectId custObjId = new ObjectId(customerId);

        Query openQuery = new Query(TenantCriteria.of(shopId)
                .and("customerId").is(custObjId)
                .and("status").in(OPEN_STATUSES));
        long openOrders = mongoTemplate.count(openQuery, Order.class);

        Query returnQuery = new Query(TenantCriteria.of(shopId)
                .and("customerId").is(custObjId)
                .and("status").is(OrderStatus.RETURNED)
                .and("returnedAt").gte(returnedSince))
                .with(Sort.by(Sort.Order.desc("returnedAt")))
                .limit(1);
        returnQuery.fields().include("returnedAt");
        Order latestReturn = mongoTemplate.findOne(returnQuery, Order.class);
        Instant latestAt = latestReturn != null ? latestReturn.getReturnedAt() : null;
        return new Signals(openOrders, latestAt);
    }
}
