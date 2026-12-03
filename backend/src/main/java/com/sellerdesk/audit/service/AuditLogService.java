package com.sellerdesk.audit.service;

import com.sellerdesk.analytics.service.AnalyticsRange;
import com.sellerdesk.audit.dto.AuditActionOption;
import com.sellerdesk.audit.dto.AuditLogResponse;
import com.sellerdesk.audit.repository.AuditLogRepository;
import com.sellerdesk.common.dto.PageResponse;
import com.sellerdesk.common.error.FieldValidationException;
import com.sellerdesk.common.security.CurrentUser;
import com.sellerdesk.common.util.Normalize;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Shop-owner read access to the shop's audit log (docs/modules/AUDIT.md §7).
 */
@Service
@RequiredArgsConstructor
public class AuditLogService {

    private final AuditLogRepository repository;
    private final CurrentUser currentUser;
    private final Clock clock;

    public PageResponse<AuditLogResponse> list(String from, String to, String action, String actorId,
                                               String targetType, String targetId, int page, int size) {
        String shopId = currentUser.shopId();
        AnalyticsRange range = AnalyticsRange.parse(from, to, clock);
        AuditLogRepository.Filter filter = new AuditLogRepository.Filter(
                range.start(),
                range.end(),
                parseAction(action),
                Normalize.trimToNull(actorId),
                normalizeTargetType(targetType),
                Normalize.trimToNull(targetId));
        AuditLogRepository.SearchResult result = repository.search(shopId, filter, page, size);
        return PageResponse.of(
                result.content().stream().map(AuditLogResponse::from).toList(),
                page, size, result.totalElements());
    }

    public List<AuditActionOption> actions() {
        return AuditAction.shopActions().stream()
                .map(a -> new AuditActionOption(a, a.label()))
                .toList();
    }

    private static AuditAction parseAction(String value) {
        String trimmed = Normalize.trimToNull(value);
        if (trimmed == null) {
            return null;
        }
        try {
            AuditAction parsed = AuditAction.valueOf(trimmed.toUpperCase(Locale.ROOT));
            if (parsed.isPlatformOnly()) {
                throw new FieldValidationException("action", "must be a shop audit action");
            }
            return parsed;
        } catch (IllegalArgumentException e) {
            throw new FieldValidationException("action", "unknown audit action");
        }
    }

    private static String normalizeTargetType(String value) {
        String trimmed = Normalize.trimToNull(value);
        return trimmed == null ? null : trimmed.toUpperCase(Locale.ROOT);
    }
}
