package com.sellerdesk.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.sellerdesk.notification.model.Notification;
import com.sellerdesk.notification.model.NotificationLink;
import com.sellerdesk.notification.service.NotificationLinkIdMigration;
import com.sellerdesk.testsupport.MongoIntegrationTestBase;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Old notifications stored {@code link._id}; the migration moves it to {@code link.id}. */
class NotificationLinkIdMigrationTest extends MongoIntegrationTestBase {

    @Autowired
    private NotificationLinkIdMigration migration;

    @Test
    void movesTheOldLinkIdAndIsIdempotent() {
        ObjectId orderId = new ObjectId();
        ObjectId oldId = new ObjectId();
        ObjectId dashboardId = new ObjectId();
        mongoTemplate.insert(new Document("_id", oldId).append("shopId", new ObjectId()).append("title", "old")
                .append("link", new Document("_id", orderId).append("kind", "ORDER")), "notifications");
        mongoTemplate.insert(new Document("_id", dashboardId).append("shopId", new ObjectId()).append("title", "daily")
                .append("link", new Document("kind", "DASHBOARD")), "notifications");

        assertThat(migration.backfill()).isOne();
        assertThat(migration.backfill()).isZero();

        Document link = mongoTemplate.findById(oldId, Document.class, "notifications").get("link", Document.class);
        assertThat(link).doesNotContainKey("_id").containsEntry("id", orderId.toHexString()).containsEntry("kind", "ORDER");
        assertThat(mongoTemplate.findById(oldId, Notification.class).getLink())
                .isEqualTo(new NotificationLink(NotificationLink.Kind.ORDER, orderId.toHexString()));
        assertThat(mongoTemplate.findById(dashboardId, Document.class, "notifications").get("link", Document.class))
                .isEqualTo(new Document("kind", "DASHBOARD"));
    }
}
