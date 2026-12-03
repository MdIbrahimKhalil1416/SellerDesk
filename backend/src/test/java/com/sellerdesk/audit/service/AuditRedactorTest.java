package com.sellerdesk.audit.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AuditRedactorTest {

    @Test
    void redactsSecretKeys() {
        Map<String, String> raw = new LinkedHashMap<>();
        raw.put("password", "secret123");
        raw.put("newPassword", "pass456");
        raw.put("refreshToken", "abc");
        raw.put("otp", "123456");
        raw.put("apiKey", "key-1");
        raw.put("authorization", "Bearer foo");
        raw.put("cookie", "sd_refresh=bar");
        raw.put("status", "CANCELLED");

        Map<String, String> clean = AuditRedactor.redactDetails(raw);
        assertThat(clean.get("password")).isEqualTo(AuditRedactor.REDACTED);
        assertThat(clean.get("newPassword")).isEqualTo(AuditRedactor.REDACTED);
        assertThat(clean.get("refreshToken")).isEqualTo(AuditRedactor.REDACTED);
        assertThat(clean.get("otp")).isEqualTo(AuditRedactor.REDACTED);
        assertThat(clean.get("apiKey")).isEqualTo(AuditRedactor.REDACTED);
        assertThat(clean.get("authorization")).isEqualTo(AuditRedactor.REDACTED);
        assertThat(clean.get("cookie")).isEqualTo(AuditRedactor.REDACTED);
        assertThat(clean.get("status")).isEqualTo("CANCELLED");
    }

    @Test
    void redactsJwtAndBcryptValuesRegardlessOfKey() {
        Map<String, String> raw = new LinkedHashMap<>();
        raw.put("payload", "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NSJ9.signatureHere123");
        raw.put("credential", "$2a$12$abcdefghijklmnopqrstuvwxyz01234567890123456789012345");
        raw.put("credential2", "$2b$10$abcdefghijklmnopqrstuvwxyz01234567890123456789012345");

        Map<String, String> clean = AuditRedactor.redactDetails(raw);
        assertThat(clean.values()).containsOnly(AuditRedactor.REDACTED);
        assertThat(AuditRedactor.redactSummary("Leaked eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.sig12345"))
                .isEqualTo(AuditRedactor.REDACTED);
    }

    @Test
    void truncatesValuesAndCapsKeysAt20() {
        Map<String, String> raw = new LinkedHashMap<>();
        for (int i = 0; i < 25; i++) {
            raw.put("k" + i, "v".repeat(250));
        }

        Map<String, String> clean = AuditRedactor.redactDetails(raw);
        assertThat(clean).hasSize(AuditRedactor.MAX_KEYS);
        assertThat(clean.get("k0")).hasSize(AuditRedactor.MAX_LENGTH);
        assertThat(AuditRedactor.redactSummary("s".repeat(250))).hasSize(AuditRedactor.MAX_LENGTH);
    }
}
