package com.sellerdesk.platform.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.sellerdesk.auth.model.User;
import com.sellerdesk.auth.model.UserStatus;
import com.sellerdesk.auth.repository.UserRepository;
import com.sellerdesk.common.security.Role;
import com.sellerdesk.platform.config.PlatformProperties;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

class PlatformAdminSeederTest {

    private static final String SECRET_PASSWORD = "SuperSecretAdminPassword2026!";

    private final UserRepository userRepository = mock(UserRepository.class);
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder(4);
    private final PlatformSeedAuditHelper seedAuditHelper = mock(PlatformSeedAuditHelper.class);

    private Logger seederLogger;
    private ListAppender<ILoggingEvent> appender;

    @BeforeEach
    void attachLogAppender() {
        seederLogger = (Logger) LoggerFactory.getLogger(PlatformAdminSeeder.class);
        appender = new ListAppender<>();
        appender.start();
        seederLogger.addAppender(appender);
    }

    @AfterEach
    void detachLogAppender() {
        seederLogger.detachAppender(appender);
    }

    @Test
    void seedsAdminWithBcryptHashNullShopNoPermissionsAndMaskedLog() {
        when(userRepository.findByEmail("admin@sellerdesk.app")).thenReturn(Optional.empty());
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            u.setId("admin-1");
            return u;
        });

        PlatformProperties props = new PlatformProperties("  ADMIN@SellerDesk.app ", SECRET_PASSWORD);
        assertThat(props.toString()).doesNotContain(SECRET_PASSWORD).contains("[PROTECTED]");

        new PlatformAdminSeeder(props, userRepository, passwordEncoder, seedAuditHelper).seed();

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        User saved = captor.getValue();
        assertThat(saved.getEmail()).isEqualTo("admin@sellerdesk.app");
        assertThat(saved.getRole()).isEqualTo(Role.PLATFORM_ADMIN);
        assertThat(saved.getShopId()).isNull();
        assertThat(saved.getPermissions()).isEmpty();
        assertThat(saved.getStatus()).isEqualTo(UserStatus.ACTIVE);
        assertThat(passwordEncoder.matches(SECRET_PASSWORD, saved.getPasswordHash())).isTrue();

        verify(seedAuditHelper).recordAdminSeeded("admin-1");

        String logs = allLogs();
        assertThat(logs).contains("a***@sellerdesk.app");
        assertThat(logs).doesNotContain(SECRET_PASSWORD).doesNotContain(saved.getPasswordHash());
    }

    @Test
    void runningTwiceIsIdempotentAndDoesNotOverwritePassword() {
        User existing = new User();
        existing.setId("admin-1");
        existing.setEmail("admin@sellerdesk.app");
        existing.setRole(Role.PLATFORM_ADMIN);
        existing.setPasswordHash("existing-hash");
        when(userRepository.findByEmail("admin@sellerdesk.app")).thenReturn(Optional.of(existing));

        PlatformProperties props = new PlatformProperties("admin@sellerdesk.app", SECRET_PASSWORD);
        new PlatformAdminSeeder(props, userRepository, passwordEncoder, seedAuditHelper).seed();

        verify(userRepository, never()).save(any());
        verifyNoInteractions(seedAuditHelper);
        assertThat(existing.getPasswordHash()).isEqualTo("existing-hash");
    }

    @Test
    void missingEnvOrShortPasswordWarnsAndDoesNotCreate() {
        String tinyPw = "tooTinyPw9";
        new PlatformAdminSeeder(new PlatformProperties("", SECRET_PASSWORD), userRepository, passwordEncoder, seedAuditHelper).seed();
        new PlatformAdminSeeder(new PlatformProperties("admin@sellerdesk.app", ""), userRepository, passwordEncoder, seedAuditHelper).seed();
        new PlatformAdminSeeder(new PlatformProperties("admin@sellerdesk.app", tinyPw), userRepository, passwordEncoder, seedAuditHelper).seed();

        verify(userRepository, never()).save(any());
        verifyNoInteractions(seedAuditHelper);
        assertThat(appender.list).hasSize(3);
        assertThat(appender.list).allMatch(e -> e.getLevel() == Level.WARN);
        assertThat(allLogs()).doesNotContain(tinyPw).doesNotContain(SECRET_PASSWORD);
    }

    @Test
    void shopUserEmailIsNeverConvertedAndLogsError() {
        User owner = new User();
        owner.setId("owner-1");
        owner.setEmail("owner@example.com");
        owner.setRole(Role.SHOP_OWNER);
        owner.setShopId("shop1");
        when(userRepository.findByEmail("owner@example.com")).thenReturn(Optional.of(owner));

        PlatformProperties props = new PlatformProperties("owner@example.com", SECRET_PASSWORD);
        new PlatformAdminSeeder(props, userRepository, passwordEncoder, seedAuditHelper).seed();

        verify(userRepository, never()).save(any());
        verifyNoInteractions(seedAuditHelper);
        assertThat(owner.getRole()).isEqualTo(Role.SHOP_OWNER);
        assertThat(appender.list).anyMatch(e -> e.getLevel() == Level.ERROR);
    }

    private String allLogs() {
        return appender.list.stream()
                .map(ILoggingEvent::getFormattedMessage)
                .reduce("", (a, b) -> a + "\n" + b);
    }
}
