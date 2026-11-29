package com.sellerdesk.notification.model;

import com.sellerdesk.common.security.Permission;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;

/**
 * One in-app alert of a shop (docs/modules/NOTIFICATIONS.md §2). One document per alert, not per
 * user: who sees it follows {@link #requiredPermission}; who has read it is {@link #readBy}.
 *
 * <p><b>Dedupe</b>: {@code {shopId, dedupeKey}} is unique, so creating the same alert again (a job
 * that runs every 30 minutes, an event delivered twice, two instances) is a duplicate-key error,
 * which means "already told": nothing happens and no email goes out twice.
 *
 * <p><b>Cleanup</b>: MongoDB deletes a notification by itself once {@link #expiresAt} has passed
 * (TTL index, checked about once a minute). That index cannot start with {@code shopId} (a TTL index
 * has one field); no query uses it, only the database's own clean-up.
 */
@Getter
@Setter
@NoArgsConstructor
@ToString
@Document("notifications")
@CompoundIndexes({
        @CompoundIndex(name = "shopId_dedupeKey", def = "{'shopId': 1, 'dedupeKey': 1}", unique = true),
        @CompoundIndex(name = "shopId_requiredPermission_createdAt_id",
                def = "{'shopId': 1, 'requiredPermission': 1, 'createdAt': -1, '_id': -1}")
})
public class Notification {

    @Id
    private String id;

    @Field(targetType = FieldType.OBJECT_ID)
    private String shopId;

    private NotificationType type;

    private Severity severity;

    private String title;

    private String message;

    private NotificationLink link;

    private Permission requiredPermission;

    private String dedupeKey;

    /** Users who marked it read. Marking read never hides it from anyone else. */
    @Field(targetType = FieldType.OBJECT_ID)
    private List<String> readBy = new ArrayList<>();

    /** Only for types that email and shops that opted in. */
    private EmailStatus email;

    private Instant createdAt;

    @Indexed(name = "expiresAt_ttl", expireAfterSeconds = 0)
    private Instant expiresAt;
}
