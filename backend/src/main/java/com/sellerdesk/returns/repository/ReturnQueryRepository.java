package com.sellerdesk.returns.repository;

import com.sellerdesk.common.security.TenantCriteria;
import com.sellerdesk.returns.model.ReturnKind;
import com.sellerdesk.returns.model.ReturnReason;
import com.sellerdesk.returns.model.ReturnRecord;
import com.sellerdesk.returns.model.ReturnSource;
import com.sellerdesk.returns.model.ReturnStatus;
import java.time.Instant;
import java.util.Collection;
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
 * Targeted writes to one return, and the return list. Every write states the status it expects
 * (and for edits the version) in its filter, so two people can never overwrite each other and a
 * return can never be received twice.
 */
@Repository
@RequiredArgsConstructor
public class ReturnQueryRepository {

    private final MongoTemplate mongoTemplate;

    /**
     * Applies {@code update} (plus {@code version + 1}) only if the return is still in one of
     * {@code expectedStatuses} and, when given, still has {@code expectedVersion}.
     *
     * @return true if the return matched and was changed
     */
    public boolean updateIf(String shopId, String returnId, Collection<ReturnStatus> expectedStatuses,
                            Long expectedVersion, Update update) {
        Criteria criteria = TenantCriteria.of(shopId).and("_id").is(new ObjectId(returnId))
                .and("status").in(expectedStatuses.stream().map(Enum::name).toList());
        if (expectedVersion != null) {
            criteria = criteria.and("version").is(expectedVersion);
        }
        update.inc("version", 1);
        return mongoTemplate.updateFirst(new Query(criteria), update, ReturnRecord.class).getMatchedCount() == 1;
    }

    /**
     * Filters of the list; {@code null} / empty = no filter.
     *
     * @param toExclusive {@code createdAt < toExclusive}
     * @param orderNumber the order number alone ({@code 1042})
     * @param phone       normalized customer phone
     */
    public record ListFilter(Set<ReturnStatus> statuses, ReturnReason reason, ReturnKind kind, ReturnSource source,
                             Instant from, Instant toExclusive, Long orderNumber, String phone, int page, int size) {
    }

    public record ListResult(List<ReturnRecord> content, long totalElements) {
    }

    /** One page, newest first ({@code createdAt}, then {@code _id} so equal times page stably). */
    public ListResult list(String shopId, ListFilter f) {
        Criteria criteria = TenantCriteria.of(shopId);
        if (f.statuses() != null && !f.statuses().isEmpty()) {
            criteria = criteria.and("status").in(f.statuses().stream().map(Enum::name).sorted().toList());
        }
        if (f.reason() != null) {
            criteria = criteria.and("reason").is(f.reason().name());
        }
        if (f.kind() != null) {
            criteria = criteria.and("kind").is(f.kind().name());
        }
        if (f.source() != null) {
            criteria = criteria.and("source").is(f.source().name());
        }
        if (f.orderNumber() != null) {
            criteria = criteria.and("orderNumberValue").is(f.orderNumber());
        }
        if (f.phone() != null) {
            criteria = criteria.and("customerPhone").is(f.phone());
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
        long total = mongoTemplate.count(query, ReturnRecord.class);
        query.with(Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("_id")))
                .skip((long) f.page() * f.size())
                .limit(f.size());
        return new ListResult(mongoTemplate.find(query, ReturnRecord.class), total);
    }
}
