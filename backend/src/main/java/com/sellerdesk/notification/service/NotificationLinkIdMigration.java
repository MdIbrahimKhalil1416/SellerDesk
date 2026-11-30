package com.sellerdesk.notification.service;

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
 * One-time data fix for notifications saved before {@code NotificationLink.id} had
 * {@code @Field("id")}: Spring Data stored the link's id as {@code link._id} (an ObjectId), so it
 * read back as {@code null} and the frontend could not build the link. This moves it to
 * {@code link.id} as a string, as documented in docs/SCHEMA.md.
 *
 * <p>Runs once (marker in {@code migrations}), for all shops at once: it is a data migration of
 * the platform, not tenant code, and each update only moves a value inside the same document, so
 * no shop's data can reach another. Idempotent ({@code link._id} must exist), so a second run or
 * two instances starting together change nothing.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationLinkIdMigration {

    static final String MIGRATION_ID = "2026-11-30-notification-link-id";

    private final MongoTemplate mongoTemplate;

    @EventListener(ApplicationReadyEvent.class)
    public void run() {
        try {
            if (mongoTemplate.exists(Query.query(Criteria.where("_id").is(MIGRATION_ID)), "migrations")) {
                return;
            }
            long changed = backfill();
            mongoTemplate.insert(new Document("_id", MIGRATION_ID).append("at", Instant.now()), "migrations");
            log.info("Migration {}: {} notification(s) updated", MIGRATION_ID, changed);
        } catch (RuntimeException e) {
            log.warn("Migration {} failed (runs again on the next start): {}", MIGRATION_ID, e.toString());
        }
    }

    /** Moves {@code link._id} to {@code link.id} (as a string). Public for tests. @return notifications changed */
    public long backfill() {
        Document filter = new Document("link._id", new Document("$exists", true));
        List<Document> pipeline = List.of(
                new Document("$set", new Document("link.id", new Document("$toString", "$link._id"))),
                new Document("$unset", "link._id"));
        return mongoTemplate.getCollection("notifications").updateMany(filter, pipeline).getModifiedCount();
    }
}
