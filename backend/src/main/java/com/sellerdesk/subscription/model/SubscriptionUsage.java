package com.sellerdesk.subscription.model;

import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;

/**
 * Per-shop monthly order usage counter (docs/modules/SUBSCRIPTION.md §4.2).
 *
 * <p>Keyed by {@code {shopId, period}} where {@code period} is {@code YYYY-MM} in Asia/Dhaka,
 * giving an automatic monthly reset without a cron job. Old usage documents expire via TTL
 * (single-field index exception required by MongoDB).
 */
@Getter
@Setter
@NoArgsConstructor
@Document("subscription_usage")
@CompoundIndexes({
        @CompoundIndex(
                name = "shopId_period_unique",
                def = "{'shopId': 1, 'period': 1}",
                unique = true)
})
public class SubscriptionUsage {

    @Id
    private String id;

    @Field(targetType = FieldType.OBJECT_ID)
    private String shopId;

    private String period;

    private int ordersCreated;

    @Indexed(name = "expiresAt_ttl", expireAfter = "0s")
    private Instant expiresAt;
}
