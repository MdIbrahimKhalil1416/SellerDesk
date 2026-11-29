package com.sellerdesk.cod.repository;

import com.sellerdesk.cod.model.Settlement;
import com.sellerdesk.cod.model.SettlementStatus;
import com.sellerdesk.common.security.TenantCriteria;
import com.sellerdesk.courier.model.CourierCode;
import java.time.Instant;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

/** Conditional writes to one settlement, the list, and the outstanding sums. */
@Repository
@RequiredArgsConstructor
public class SettlementQueryRepository {

    private final MongoTemplate mongoTemplate;

    /**
     * Applies {@code update} (plus {@code version + 1}) only if the settlement still has
     * {@code expectedVersion} and one of {@code expectedStatuses}.
     */
    public boolean updateIf(String shopId, String settlementId, long expectedVersion,
                            Collection<SettlementStatus> expectedStatuses, Update update) {
        Criteria criteria = TenantCriteria.of(shopId).and("_id").is(new ObjectId(settlementId))
                .and("version").is(expectedVersion)
                .and("status").in(expectedStatuses.stream().map(Enum::name).toList());
        update.inc("version", 1);
        return mongoTemplate.updateFirst(new Query(criteria), update, Settlement.class).getMatchedCount() == 1;
    }

    /** @param toExclusive {@code createdAt < toExclusive} */
    public record ListFilter(SettlementStatus status, CourierCode provider, Instant from, Instant toExclusive,
                             int page, int size) {
    }

    public record ListResult(List<Settlement> content, long totalElements) {
    }

    public ListResult list(String shopId, ListFilter f) {
        Criteria criteria = TenantCriteria.of(shopId);
        if (f.status() != null) {
            criteria = criteria.and("status").is(f.status().name());
        }
        if (f.provider() != null) {
            criteria = criteria.and("provider").is(f.provider().name());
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
        Query query = new Query(criteria);
        long total = mongoTemplate.count(query, Settlement.class);
        query.with(Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("_id")))
                .skip((long) f.page() * f.size()).limit(f.size());
        query.fields().exclude("items", "voidedItems", "payments");
        return new ListResult(mongoTemplate.find(query, Settlement.class), total);
    }

    public record OpenSums(CourierCode provider, long count, long expected, long received) {
    }

    /** Per provider: settlements still waiting for money (PENDING, PARTIAL, DISPUTED). */
    public List<OpenSums> openSums(String shopId) {
        Aggregation aggregation = Aggregation.newAggregation(
                Aggregation.match(TenantCriteria.of(shopId).and("status").in(SettlementStatus.PENDING.name(),
                        SettlementStatus.PARTIAL.name(), SettlementStatus.DISPUTED.name())),
                Aggregation.group("provider").count().as("count").sum("expectedAmount").as("expected")
                        .sum("receivedAmount").as("received"));
        return mongoTemplate.aggregate(aggregation, "cod_settlements", Document.class).getMappedResults().stream()
                .map(d -> new OpenSums(CourierCode.valueOf(d.getString("_id")), number(d.get("count")),
                        number(d.get("expected")), number(d.get("received"))))
                .toList();
    }

    private static long number(Object value) {
        return value instanceof Number n ? n.longValue() : 0L;
    }
}
