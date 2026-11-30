package com.sellerdesk.notification.model;

import org.springframework.data.mongodb.core.mapping.Field;

/**
 * Where a notification points. The frontend builds the URL from {@code kind} and {@code id}; the
 * backend never stores a URL.
 *
 * <p>{@code @Field("id")} is required: without it Spring Data treats a property named {@code id}
 * as the document id even in an embedded object, and stores it as {@code link._id} (converted to
 * an ObjectId) instead of {@code link.id} as documented in docs/SCHEMA.md.
 *
 * @param id the record's id; {@code null} for {@code DASHBOARD} / {@code INVENTORY}
 */
public record NotificationLink(Kind kind, @Field("id") String id) {

    public enum Kind {
        ORDER, RETURN, SETTLEMENT, VARIANT, INVENTORY, DASHBOARD
    }
}
