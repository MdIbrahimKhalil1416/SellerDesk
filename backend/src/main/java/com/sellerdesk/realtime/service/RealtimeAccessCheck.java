package com.sellerdesk.realtime.service;

import com.sellerdesk.common.security.AppUserDetails;
import com.sellerdesk.common.security.AppUserDetailsService;
import com.sellerdesk.common.security.Role;
import java.util.Objects;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;

/**
 * The same checks as the JWT filter, for a socket: user still ACTIVE, same {@code tokenVersion},
 * same shop, shop not suspended (docs/modules/REALTIME.md §3 step 6, §5). Uses the cached user
 * loader, so the 60 s sweep costs almost nothing.
 */
@Component
@RequiredArgsConstructor
public class RealtimeAccessCheck {

    private final AppUserDetailsService users;

    /** @return the close status when the session must end, empty when it may stay open */
    public Optional<CloseStatus> check(String userId, String shopId, int tokenVersion) {
        AppUserDetails user;
        try {
            user = users.loadUserById(userId);
        } catch (RuntimeException e) {
            return Optional.of(RealtimeCloseCodes.UNAUTHORIZED);
        }
        if (user.role() == Role.PLATFORM_ADMIN || user.shopId() == null) {
            return Optional.of(RealtimeCloseCodes.FORBIDDEN);
        }
        if (!user.isEnabled() || user.tokenVersion() != tokenVersion || !Objects.equals(user.shopId(), shopId)) {
            return Optional.of(RealtimeCloseCodes.UNAUTHORIZED);
        }
        if (users.isShopSuspended(shopId)) {
            return Optional.of(RealtimeCloseCodes.SHOP_SUSPENDED);
        }
        return Optional.empty();
    }
}
