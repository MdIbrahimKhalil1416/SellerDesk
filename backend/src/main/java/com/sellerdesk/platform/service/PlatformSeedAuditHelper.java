package com.sellerdesk.platform.service;

import com.sellerdesk.audit.service.AuditAction;
import com.sellerdesk.audit.service.Audited;
import org.springframework.stereotype.Component;

/**
 * Separated into its own bean so {@link PlatformAdminSeeder} invokes {@link #recordAdminSeeded}
 * through the Spring AOP proxy and {@link Audited} records {@code PLATFORM_ADMIN_SEEDED}.
 */
@Component
public class PlatformSeedAuditHelper {

    @Audited(
            action = AuditAction.PLATFORM_ADMIN_SEEDED,
            targetType = "USER",
            targetId = "#userId",
            summary = "'Platform admin seeded'")
    public void recordAdminSeeded(String userId) {
        // Intentionally empty; @Audited captures the event.
    }
}
