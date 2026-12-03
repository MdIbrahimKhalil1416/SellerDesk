package com.sellerdesk.common.config;

import com.sellerdesk.customer.model.RiskRuleCode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Type-safe access to our own settings under the {@code sellerdesk.*} prefix in application.yml.
 *
 * <p>{@code @Validated} makes the app fail at startup with a clear message if a value is
 * missing or invalid, instead of failing later on the first request that needs it.
 */
@Validated
@ConfigurationProperties(prefix = "sellerdesk")
public record AppProperties(
        /*
         * The URL the browser uses for SellerDesk (APP_URL), e.g. https://sellerdesk.onrender.com.
         * Frontend and API share this one origin. The refresh endpoint rejects any other Origin.
         *
         * Must look like a browser Origin: scheme + host (+ port), no path, no trailing slash.
         * If APP_URL is not set, Spring keeps the text "${APP_URL}" as the value. Without this
         * check the app would start and then reject every refresh. With it, startup fails and
         * names the missing setting.
         */
        @NotBlank
        @Pattern(regexp = "https?://[^/\\s]+",
                message = "must be the app's origin, e.g. https://sellerdesk.onrender.com (set APP_URL; no trailing slash)")
        String appUrl,
        @Valid @NotNull Jwt jwt,
        @Valid @NotNull Mail mail,
        @Valid @NotNull RefreshCookie refreshCookie,
        @Valid @NotNull Audit audit,
        @Valid @NotNull Risk risk) {

    public record Jwt(
            @NotBlank @Size(min = 32, message = "must be at least 32 characters") String secret,
            @NotNull Duration accessTokenTtl,
            @NotNull Duration refreshTokenTtl) {
    }

    /** @param from sender address, e.g. {@code SellerDesk <no-reply@sellerdesk.app>} */
    public record Mail(@NotBlank String from) {
    }

    /**
     * Attributes of the refresh-token cookie (docs/SECURITY.md §2).
     *
     * <p>Frontend and API are on the same origin, so the cookie is always first-party.
     * {@code SameSite=None} is not allowed: it would let other sites send the cookie.
     *
     * @param sameSite {@code Strict} or {@code Lax}
     * @param secure   send the cookie over HTTPS only
     */
    public record RefreshCookie(
            @NotBlank @Pattern(regexp = "Strict|Lax", message = "must be Strict or Lax") String sameSite,
            boolean secure) {
    }

    /** Audit log settings (docs/modules/AUDIT.md §10). */
    public record Audit(
            boolean enabled,
            @NotNull Duration retention,
            @Min(1) @Max(100_000) int queueCapacity) {

        public static final Duration MIN_RETENTION = Duration.ofDays(30);

        @AssertTrue(message = "audit retention must be at least P30D (30 days)")
        public boolean isRetentionValid() {
            return retention != null && retention.compareTo(MIN_RETENTION) >= 0;
        }

        public static Audit defaults() {
            return new Audit(true, Duration.ofDays(365), 1000);
        }
    }

    /** Customer risk scoring settings (docs/modules/RISK.md §6). */
    public record Risk(
            @Min(1) int minFinished,
            @Min(0) long highCodAmount,
            @Min(1) int openOrdersLimit,
            @Min(1) int recentReturnDays,
            @Valid @NotNull Thresholds thresholds,
            @NotNull Map<RiskRuleCode, Integer> weights,
            @Valid @NotNull Rates rates) {

        public record Thresholds(@Min(1) @Max(99) int medium, @Min(2) @Max(100) int high) {
            @AssertTrue(message = "risk medium threshold must be strictly less than high threshold")
            public boolean isOrdered() {
                return medium < high;
            }
        }

        public record Rates(
                @Min(1) @Max(100) int rtoHighPercent,
                @Min(1) @Max(100) int rtoMediumPercent,
                @Min(1) @Max(100) int cancelHighPercent) {
        }

        @AssertTrue(message = "every scored risk rule must have a weight between 0 and 100")
        public boolean isWeightsValid() {
            if (weights == null) {
                return false;
            }
            for (RiskRuleCode code : RiskRuleCode.SCORED_RULES) {
                Integer w = weights.get(code);
                if (w == null || w < 0 || w > 100) {
                    return false;
                }
            }
            return true;
        }

        public int weightOf(RiskRuleCode code) {
            return weights == null ? 0 : weights.getOrDefault(code, 0);
        }

        public static Risk defaults() {
            EnumMap<RiskRuleCode, Integer> w = new EnumMap<>(RiskRuleCode.class);
            w.put(RiskRuleCode.RTO_RATE_HIGH, 40);
            w.put(RiskRuleCode.RTO_RATE_MEDIUM, 20);
            w.put(RiskRuleCode.CANCEL_RATE_HIGH, 15);
            w.put(RiskRuleCode.NEW_CUSTOMER, 10);
            w.put(RiskRuleCode.HIGH_COD, 15);
            w.put(RiskRuleCode.NO_ADVANCE_HIGH_COD, 10);
            w.put(RiskRuleCode.OPEN_ORDERS, 10);
            w.put(RiskRuleCode.RECENT_RETURN, 10);
            return new Risk(2, 500_000L, 2, 30, new Thresholds(30, 60), Map.copyOf(w), new Rates(50, 25, 50));
        }
    }
}
