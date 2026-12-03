package com.sellerdesk.audit.dto;

import com.sellerdesk.audit.model.AuditLog;
import com.sellerdesk.audit.service.AuditAction;
import java.time.Instant;
import java.util.Map;

/**
 * Audit entry returned to the shop owner (docs/modules/AUDIT.md §7).
 * {@code ip} is intentionally omitted for shop owners.
 */
public record AuditLogResponse(
        String id,
        AuditAction action,
        String targetType,
        String targetId,
        String actorId,
        String actorName,
        String actorRole,
        String summary,
        Map<String, String> details,
        Instant createdAt) {

    public static AuditLogResponse from(AuditLog log) {
        return new AuditLogResponse(
                log.getId(),
                log.getAction(),
                log.getTargetType(),
                log.getTargetId(),
                log.getActorId(),
                log.getActorName(),
                log.getActorRole(),
                log.getSummary(),
                log.getDetails() == null ? Map.of() : log.getDetails(),
                log.getCreatedAt());
    }
}
