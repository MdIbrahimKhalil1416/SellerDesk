package com.sellerdesk.audit.model;

import com.sellerdesk.audit.service.AuditAction;
import java.time.Instant;
import java.util.Map;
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
 * Append-only audit entry (docs/modules/AUDIT.md §3).
 *
 * <p>Never updated or deleted by application code (no {@code @Version}, no {@code updatedAt}).
 * Old entries expire automatically via the single-field TTL index on {@link #expiresAt}
 * (documented exception to "indexes start with shopId").
 */
@Getter
@Setter
@NoArgsConstructor
@ToString(exclude = "details")
@Document("audit_logs")
@CompoundIndexes({
        @CompoundIndex(name = "shopId_createdAt_id",
                def = "{'shopId': 1, 'createdAt': -1, '_id': -1}"),
        @CompoundIndex(name = "shopId_action_createdAt_id",
                def = "{'shopId': 1, 'action': 1, 'createdAt': -1, '_id': -1}"),
        @CompoundIndex(name = "shopId_actorId_createdAt_id",
                def = "{'shopId': 1, 'actorId': 1, 'createdAt': -1, '_id': -1}"),
        @CompoundIndex(name = "shopId_targetType_targetId_createdAt",
                def = "{'shopId': 1, 'targetType': 1, 'targetId': 1, 'createdAt': -1}")
})
public class AuditLog {

    @Id
    private String id;

    @Field(targetType = FieldType.OBJECT_ID)
    private String shopId;

    private AuditScope scope;

    private AuditAction action;

    private String targetType;

    private String targetId;

    @Field(targetType = FieldType.OBJECT_ID)
    private String actorId;

    private String actorName;

    private String actorRole;

    private String summary;

    private Map<String, String> details;

    private String ip;

    private Instant createdAt;

    @Indexed(name = "expiresAt_ttl", expireAfter = "0s")
    private Instant expiresAt;
}
