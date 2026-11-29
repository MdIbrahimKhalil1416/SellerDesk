package com.sellerdesk.cod.model;

import java.time.Instant;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;

/**
 * Money the courier actually paid for a settlement (one transfer).
 *
 * @param amount     poisha, ≥ 1
 * @param receivedAt when the money arrived (entered by the user, not in the future)
 * @param requestId  client UUID (lowercase): the same payment sent twice is recorded once
 */
public record Payment(
        long amount,
        Instant receivedAt,
        PaymentMethod method,
        String reference,
        String requestId,
        @Field(targetType = FieldType.OBJECT_ID) String recordedBy,
        String recordedByName,
        Instant recordedAt) {
}
