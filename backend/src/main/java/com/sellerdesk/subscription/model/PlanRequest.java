package com.sellerdesk.subscription.model;

import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;

/**
 * Owner's plan upgrade request awaiting or settled by a platform admin
 * (docs/modules/SUBSCRIPTION.md §4.3).
 *
 * <p>Documented index exception: {@code status_createdAt} does not start with {@code shopId} and
 * exists solely for the platform-admin approval queue.
 */
@Getter
@Setter
@NoArgsConstructor
@Document("plan_requests")
@CompoundIndexes({
        @CompoundIndex(name = "shopId_createdAt", def = "{'shopId': 1, 'createdAt': -1}"),
        @CompoundIndex(
                name = "shopId_requestId_unique",
                def = "{'shopId': 1, 'requestId': 1}",
                unique = true,
                partialFilter = "{'requestId': {'$exists': true}}"),
        @CompoundIndex(name = "status_createdAt", def = "{'status': 1, 'createdAt': 1}")
})
public class PlanRequest {

    @Id
    private String id;

    @Field(targetType = FieldType.OBJECT_ID)
    private String shopId;

    private String requestId;

    private Plan fromPlan;

    private Plan toPlan;

    /** Poisha, snapshot from configuration when the request is submitted. */
    private long amount;

    private PaymentInfo payment;

    private PlanRequestStatus status;

    @Field(targetType = FieldType.OBJECT_ID)
    private String decidedBy;

    private String decidedByName;

    private Instant decidedAt;

    private String decisionNote;

    @Field(targetType = FieldType.OBJECT_ID)
    private String createdBy;

    private String createdByName;

    private Instant createdAt;

    @Version
    private Long version;
}
