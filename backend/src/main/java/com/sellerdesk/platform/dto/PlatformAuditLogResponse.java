package com.sellerdesk.platform.dto;

import com.sellerdesk.audit.model.AuditLog;
import com.sellerdesk.audit.model.AuditScope;
import com.sellerdesk.audit.service.AuditAction;
import java.time.Instant;
import java.util.Map;

/** Platform audit log row including client IP ({@code GET /api/v1/platform/audit-logs}). */
public record PlatformAuditLogResponse(
        String id,
        String shopId,
        AuditScope scope,
        AuditAction action,
        String targetType,
        String targetId,
        String actorId,
        String actorName,
        String actorRole,
        String summary,
        Map<String, String> details,
        String ip,
        Instant createdAt) {

    public static PlatformAuditLogResponse from(AuditLog entry) {
        return new PlatformAuditLogResponse(
                entry.getId(),
                entry.getShopId(),
                entry.getScope(),
                entry.getAction(),
                entry.getTargetType(),
                entry.getTargetId(),
                entry.getActorId(),
                entry.getActorName(),
                entry.getActorRole(),
                entry.getSummary(),
                entry.getDetails() == null ? Map.of() : entry.getDetails(),
                entry.getIp(),
                entry.getCreatedAt());
    }
}
