package com.sellerdesk.platform.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Platform-admin bootstrap configuration (docs/modules/PLATFORM.md §9).
 *
 * <p>{@link #toString()} always masks {@code adminPassword} so it can never appear in logs.
 */
@ConfigurationProperties(prefix = "sellerdesk.platform")
public record PlatformProperties(
        @DefaultValue("") String adminEmail,
        @DefaultValue("") String adminPassword) {

    @Override
    public String toString() {
        String maskedPw = (adminPassword == null || adminPassword.isEmpty()) ? "<empty>" : "[PROTECTED]";
        return "PlatformProperties[adminEmail=" + adminEmail + ", adminPassword=" + maskedPw + "]";
    }
}
