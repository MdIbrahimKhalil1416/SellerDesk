package com.sellerdesk.audit.repository;

import com.sellerdesk.audit.model.AuditLog;
import com.sellerdesk.audit.model.AuditScope;
import com.sellerdesk.audit.service.AuditAction;
import com.sellerdesk.common.security.TenantCriteria;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.bson.types.ObjectId;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Repository;

/**
 * Append-only repository for {@link AuditLog} (docs/modules/AUDIT.md §8 rule 3).
 *
 * <p>Exposes only {@link #insert(AuditLog)} and tenant-scoped {@link #search(String, Filter, int, int)}.
 * No {@code save}, no {@code update*}, no {@code delete*} methods exist by design.
 */
@Repository
@RequiredArgsConstructor
public class AuditLogRepository {

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("_id"));

    private final MongoTemplate mongoTemplate;

    public record Filter(
            Instant start,
            Instant end,
            AuditAction action,
            String actorId,
            String targetType,
            String targetId) {
    }

    public record SearchResult(List<AuditLog> content, long totalElements) {
    }

    /** Append a single immutable audit entry. */
    public AuditLog insert(AuditLog entry) {
        return mongoTemplate.insert(entry);
    }

    /** Shop-owner viewer query: always restricted to {@code shopId} and {@code scope = SHOP}. */
    public SearchResult search(String shopId, Filter filter, int page, int size) {
        if (filter.actorId() != null && !ObjectId.isValid(filter.actorId())) {
            return new SearchResult(List.of(), 0);
        }

        Criteria criteria = TenantCriteria.of(shopId)
                .and("scope").is(AuditScope.SHOP)
                .and("createdAt").gte(filter.start()).lt(filter.end());
        if (filter.action() != null) {
            criteria.and("action").is(filter.action());
        }
        if (filter.actorId() != null) {
            criteria.and("actorId").is(new ObjectId(filter.actorId()));
        }
        if (filter.targetType() != null) {
            criteria.and("targetType").is(filter.targetType());
        }
        if (filter.targetId() != null) {
            criteria.and("targetId").is(filter.targetId());
        }

        Query countQuery = new Query(criteria);
        long total = mongoTemplate.count(countQuery, AuditLog.class);
        if (total == 0) {
            return new SearchResult(List.of(), 0);
        }

        Query listQuery = new Query(criteria)
                .with(NEWEST_FIRST)
                .skip((long) page * size)
                .limit(size);
        List<AuditLog> items = mongoTemplate.find(listQuery, AuditLog.class);
        return new SearchResult(items, total);
    }
}
