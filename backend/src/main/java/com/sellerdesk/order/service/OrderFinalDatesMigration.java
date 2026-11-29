package com.sellerdesk.order.service;

import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

/**
 * One-time data change for analytics (docs/modules/ANALYTICS.md §7): orders finished before
 * {@code deliveredAt} / {@code returnedAt} / {@code cancelledAt} existed get them from their own
 * {@code statusHistory} (the time of the last change to that status).
 *
 * <p>Runs once (marker in {@code migrations}), for all shops at once: it is a data migration of
 * the platform, not tenant code, and each update only copies a value inside the same document, so
 * no shop's data can reach another. Idempotent ({@code $exists: false}), so a second run or two
 * instances starting together change nothing.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderFinalDatesMigration {

    static final String MIGRATION_ID = "2026-11-29-order-final-dates";
    private static final List<String[]> FIELDS = List.of(
            new String[] {"DELIVERED", "deliveredAt"},
            new String[] {"RETURNED", "returnedAt"},
            new String[] {"CANCELLED", "cancelledAt"});

    private final MongoTemplate mongoTemplate;

    @EventListener(ApplicationReadyEvent.class)
    public void run() {
        try {
            if (mongoTemplate.exists(Query.query(Criteria.where("_id").is(MIGRATION_ID)), "migrations")) {
                return;
            }
            long changed = backfill();
            mongoTemplate.insert(new Document("_id", MIGRATION_ID).append("at", Instant.now()), "migrations");
            log.info("Migration {}: {} order(s) updated", MIGRATION_ID, changed);
        } catch (RuntimeException e) {
            log.warn("Migration {} failed (runs again on the next start): {}", MIGRATION_ID, e.toString());
        }
    }

    /** Sets the missing final dates from {@code statusHistory}. Public for tests. @return orders changed */
    public long backfill() {
        long changed = 0;
        for (String[] pair : FIELDS) {
            String status = pair[0];
            String field = pair[1];
            Document filter = new Document("status", status).append(field, new Document("$exists", false));
            // The "at" of the last history entry that went to this status.
            Document lastAt = new Document("$arrayElemAt", List.of(new Document("$map", new Document("input",
                    new Document("$filter", new Document("input", new Document("$ifNull", List.of("$statusHistory", List.of())))
                            .append("cond", new Document("$eq", List.of("$$this.to", status)))))
                    .append("in", "$$this.at")), -1));
            List<Document> pipeline = List.of(new Document("$set", new Document(field, lastAt)));
            changed += mongoTemplate.getCollection("orders").updateMany(filter, pipeline).getModifiedCount();
        }
        return changed;
    }
}
