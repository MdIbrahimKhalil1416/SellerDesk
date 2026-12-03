package com.sellerdesk.subscription.model;

import com.sellerdesk.common.model.AuditableDocument;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;

/**
 * A shop's active subscription plan (docs/modules/SUBSCRIPTION.md §4.1).
 *
 * <p>Documented index exception: {@code plan_currentPeriodEnd_partial} does not start with
 * {@code shopId} and exists solely for the scheduled expiry job.
 */
@Getter
@Setter
@NoArgsConstructor
@Document("subscriptions")
@CompoundIndexes({
        @CompoundIndex(
                name = "plan_currentPeriodEnd_partial",
                def = "{'plan': 1, 'currentPeriodEnd': 1}",
                partialFilter = "{'currentPeriodEnd': {'$exists': true}}")
})
public class Subscription extends AuditableDocument {

    @Id
    private String id;

    @Indexed(name = "shopId_unique", unique = true)
    @Field(targetType = FieldType.OBJECT_ID)
    private String shopId;

    private Plan plan;

    private SubscriptionStatus status;

    private Instant currentPeriodStart;

    private Instant currentPeriodEnd;

    @Field(targetType = FieldType.OBJECT_ID)
    private String changedBy;

    private String changedByName;

    private Instant changedAt;

    @Version
    private Long version;
}
