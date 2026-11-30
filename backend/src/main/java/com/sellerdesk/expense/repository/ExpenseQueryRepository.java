package com.sellerdesk.expense.repository;

import com.sellerdesk.common.security.TenantCriteria;
import com.sellerdesk.expense.model.Expense;
import com.sellerdesk.expense.model.ExpenseCategory;
import java.time.Instant;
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

/** Expense list and conditional updates (docs/modules/PROFIT.md §2). Every query starts with {@code shopId}. */
@Repository
@RequiredArgsConstructor
public class ExpenseQueryRepository {

    private final MongoTemplate mongoTemplate;

    /**
     * @param archived    {@code true}/{@code false}, or {@code null} for both
     * @param from        {@code expenseDate >= from}, or {@code null}
     * @param toExclusive {@code expenseDate < toExclusive}, or {@code null}
     */
    public record ListFilter(Boolean archived, ExpenseCategory category, Instant from, Instant toExclusive,
                             int page, int size) {
    }

    public record ListResult(List<Expense> content, long totalElements, long totalAmount) {
    }

    /** One page, newest {@code expenseDate} first ({@code _id} breaks ties), plus the sum of the whole filter. */
    public ListResult list(String shopId, ListFilter f) {
        Criteria criteria = TenantCriteria.of(shopId);
        if (f.archived() != null) {
            criteria = criteria.and("archived").is(f.archived());
        }
        if (f.category() != null) {
            criteria = criteria.and("category").is(f.category().name());
        }
        if (f.from() != null || f.toExclusive() != null) {
            Criteria date = criteria.and("expenseDate");
            if (f.from() != null) {
                date = date.gte(Date.from(f.from()));
            }
            if (f.toExclusive() != null) {
                date = date.lt(Date.from(f.toExclusive()));
            }
            criteria = date;
        }
        Query query = new Query(criteria);
        long total = mongoTemplate.count(query, Expense.class);
        long totalAmount = total == 0 ? 0 : sum(criteria);
        query.with(Sort.by(Sort.Order.desc("expenseDate"), Sort.Order.desc("_id")))
                .skip((long) f.page() * f.size())
                .limit(f.size());
        return new ListResult(mongoTemplate.find(query, Expense.class), total, totalAmount);
    }

    private long sum(Criteria criteria) {
        Aggregation aggregation = Aggregation.newAggregation(
                Aggregation.match(criteria),
                Aggregation.group().sum("amount").as("total"));
        Document result = mongoTemplate.aggregate(aggregation, Expense.class, Document.class).getUniqueMappedResult();
        return result == null ? 0 : ((Number) result.get("total")).longValue();
    }

    /**
     * Applies {@code update} (plus {@code version + 1}) only if the expense is not archived and still
     * has {@code expectedVersion}.
     *
     * @return true if the expense matched and was changed
     */
    public boolean updateIfCurrent(String shopId, String expenseId, long expectedVersion, Update update) {
        Criteria criteria = TenantCriteria.of(shopId).and("_id").is(new ObjectId(expenseId))
                .and("archived").is(false).and("version").is(expectedVersion);
        update.inc("version", 1);
        return mongoTemplate.updateFirst(new Query(criteria), update, Expense.class).getMatchedCount() == 1;
    }

    /** Sets {@code archived} once: only an expense that is not archived yet matches. */
    public boolean archiveIfActive(String shopId, String expenseId, Update update) {
        Criteria criteria = TenantCriteria.of(shopId).and("_id").is(new ObjectId(expenseId)).and("archived").is(false);
        update.set("archived", true).inc("version", 1);
        return mongoTemplate.updateFirst(new Query(criteria), update, Expense.class).getMatchedCount() == 1;
    }
}
