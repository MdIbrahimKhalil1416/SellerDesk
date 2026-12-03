package com.sellerdesk.platform.service;

import com.sellerdesk.auth.model.User;
import com.sellerdesk.auth.model.UserStatus;
import com.sellerdesk.auth.repository.UserRepository;
import com.sellerdesk.common.security.Permission;
import com.sellerdesk.common.security.Role;
import com.sellerdesk.common.util.Normalize;
import com.sellerdesk.platform.config.PlatformProperties;
import java.util.EnumSet;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Idempotently seeds the single {@link Role#PLATFORM_ADMIN} user at startup from environment
 * variables {@code PLATFORM_ADMIN_EMAIL} and {@code PLATFORM_ADMIN_PASSWORD}
 * (docs/modules/PLATFORM.md §3). Never logs secrets, never overwrites an existing admin's
 * password, and never blocks startup if variables are missing.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PlatformAdminSeeder implements ApplicationRunner {

    static final int MIN_PASSWORD_LENGTH = 12;

    private final PlatformProperties properties;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final PlatformSeedAuditHelper seedAuditHelper;

    @Override
    public void run(ApplicationArguments args) {
        try {
            seed();
        } catch (RuntimeException e) {
            log.warn("Platform admin startup seed skipped/failed: {}", e.toString());
        }
    }

    public void seed() {
        String rawEmail = properties.adminEmail();
        String rawPassword = properties.adminPassword();
        if (rawEmail == null || rawEmail.isBlank() || rawPassword == null || rawPassword.isBlank()) {
            log.warn("Platform admin not seeded: PLATFORM_ADMIN_EMAIL or PLATFORM_ADMIN_PASSWORD is not set");
            return;
        }
        if (rawPassword.length() < MIN_PASSWORD_LENGTH) {
            log.warn("Platform admin not seeded: PLATFORM_ADMIN_PASSWORD is too short (minimum {} characters)",
                    MIN_PASSWORD_LENGTH);
            return;
        }

        String email = Normalize.email(rawEmail);
        Optional<User> existing = userRepository.findByEmail(email);
        if (existing.isPresent()) {
            if (existing.get().getRole() == Role.PLATFORM_ADMIN) {
                return;
            }
            log.error("PLATFORM_ADMIN_EMAIL belongs to a shop user; not seeded");
            return;
        }

        User admin = new User();
        admin.setEmail(email);
        admin.setName("Platform Admin");
        admin.setPasswordHash(passwordEncoder.encode(rawPassword));
        admin.setRole(Role.PLATFORM_ADMIN);
        admin.setShopId(null);
        admin.setPermissions(EnumSet.noneOf(Permission.class));
        admin.setStatus(UserStatus.ACTIVE);
        admin.setTokenVersion(0);

        User saved;
        try {
            saved = userRepository.save(admin);
        } catch (DuplicateKeyException ignored) {
            // Concurrent startup on another instance seeded the admin first.
            return;
        }

        log.info("Platform admin seeded for {}", maskEmail(email));
        seedAuditHelper.recordAdminSeeded(saved.getId());
    }

    static String maskEmail(String email) {
        int at = email.indexOf('@');
        if (at <= 0) {
            return "***";
        }
        String local = email.substring(0, at);
        String domain = email.substring(at + 1);
        return local.charAt(0) + "***@" + domain;
    }
}
