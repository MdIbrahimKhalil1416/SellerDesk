package com.sellerdesk.audit.service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Defence-in-depth redaction for audit details and summaries (docs/modules/AUDIT.md §6).
 *
 * <p>Any key matching a secret pattern or any value looking like a JWT or BCrypt hash is replaced
 * with {@link #REDACTED}. Keys are capped at {@value #MAX_KEYS} and values at {@value #MAX_LENGTH}.
 */
public final class AuditRedactor {

    public static final String REDACTED = "[REDACTED]";
    public static final int MAX_KEYS = 20;
    public static final int MAX_LENGTH = 200;

    private static final Pattern SECRET_KEY = Pattern.compile(
            "(?i).*(password|passwd|secret|token|otp|hash|cookie|authorization|apikey|api_key).*");
    private static final Pattern JWT_VALUE = Pattern.compile(
            ".*\\beyJ[A-Za-z0-9_-]{3,}\\.[A-Za-z0-9_-]{3,}\\.[A-Za-z0-9_-]{3,}\\b.*");
    private static final Pattern BCRYPT_VALUE = Pattern.compile(".*\\$2[aby]\\$\\d{2}\\$.*");

    private AuditRedactor() {
    }

    public static Map<String, String> redactDetails(Map<String, String> raw) {
        if (raw == null || raw.isEmpty()) {
            return Map.of();
        }
        Map<String, String> clean = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : raw.entrySet()) {
            if (clean.size() >= MAX_KEYS) {
                break;
            }
            String key = truncate(entry.getKey());
            if (key == null || key.isBlank()) {
                continue;
            }
            String value = entry.getValue();
            if (isSecretKey(key) || isSecretValue(value)) {
                clean.put(key, REDACTED);
            } else {
                clean.put(key, truncate(value));
            }
        }
        return clean;
    }

    public static String redactSummary(String summary) {
        if (summary == null) {
            return null;
        }
        String trimmed = summary.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (isSecretValue(trimmed)) {
            return REDACTED;
        }
        return truncate(trimmed);
    }

    static boolean isSecretKey(String key) {
        return key != null && SECRET_KEY.matcher(key).matches();
    }

    static boolean isSecretValue(String value) {
        if (value == null) {
            return false;
        }
        return JWT_VALUE.matcher(value).matches() || BCRYPT_VALUE.matcher(value).matches();
    }

    static String truncate(String value) {
        if (value == null) {
            return null;
        }
        return value.length() <= MAX_LENGTH ? value : value.substring(0, MAX_LENGTH);
    }
}
