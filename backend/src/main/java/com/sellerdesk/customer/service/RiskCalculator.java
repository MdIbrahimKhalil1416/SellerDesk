package com.sellerdesk.customer.service;

import com.sellerdesk.common.config.AppProperties;
import com.sellerdesk.customer.dto.RiskResponse;
import com.sellerdesk.customer.model.RiskFlagType;
import com.sellerdesk.customer.model.RiskLevel;
import com.sellerdesk.customer.model.RiskRuleCode;
import com.sellerdesk.order.model.RiskSnapshot;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * Pure, deterministic rule-based risk score calculator (docs/modules/RISK.md §3).
 * Integer arithmetic only; capped at 100.
 */
public final class RiskCalculator {

    private RiskCalculator() {
    }

    public static RiskResponse evaluate(RiskInputs in, AppProperties.Risk config, Instant computedAt) {
        List<RiskResponse.Reason> reasons = new ArrayList<>();
        int rawScore = 0;

        int finished = in.deliveredOrders() + in.returnedOrders();
        int rtoHighPct = config.rates().rtoHighPercent();
        int rtoMedPct = config.rates().rtoMediumPercent();
        int cancelHighPct = config.rates().cancelHighPercent();

        boolean rtoHighMatched = finished >= config.minFinished()
                && (long) in.returnedOrders() * 100L >= (long) rtoHighPct * finished;
        if (rtoHighMatched) {
            int w = config.weightOf(RiskRuleCode.RTO_RATE_HIGH);
            if (w > 0) {
                rawScore += w;
                reasons.add(new RiskResponse.Reason(RiskRuleCode.RTO_RATE_HIGH, w,
                        RiskReasons.rtoHigh(in.returnedOrders(), finished)));
            }
        } else if (finished >= config.minFinished()
                && (long) in.returnedOrders() * 100L >= (long) rtoMedPct * finished) {
            int w = config.weightOf(RiskRuleCode.RTO_RATE_MEDIUM);
            if (w > 0) {
                rawScore += w;
                reasons.add(new RiskResponse.Reason(RiskRuleCode.RTO_RATE_MEDIUM, w,
                        RiskReasons.rtoMedium(in.returnedOrders(), finished)));
            }
        }

        if (in.totalOrders() >= config.minFinished()
                && (long) in.cancelledOrders() * 100L >= (long) cancelHighPct * in.totalOrders()) {
            int w = config.weightOf(RiskRuleCode.CANCEL_RATE_HIGH);
            if (w > 0) {
                rawScore += w;
                reasons.add(new RiskResponse.Reason(RiskRuleCode.CANCEL_RATE_HIGH, w,
                        RiskReasons.cancelHigh(in.cancelledOrders(), in.totalOrders())));
            }
        }

        if (finished == 0) {
            int w = config.weightOf(RiskRuleCode.NEW_CUSTOMER);
            if (w > 0) {
                rawScore += w;
                reasons.add(new RiskResponse.Reason(RiskRuleCode.NEW_CUSTOMER, w, RiskReasons.newCustomer()));
            }
        }

        if (in.codAmount() != null && in.codAmount() >= config.highCodAmount()) {
            int wHighCod = config.weightOf(RiskRuleCode.HIGH_COD);
            if (wHighCod > 0) {
                rawScore += wHighCod;
                reasons.add(new RiskResponse.Reason(RiskRuleCode.HIGH_COD, wHighCod,
                        RiskReasons.highCod(in.codAmount(), config.highCodAmount())));
            }
            if (in.advancePaid() == null || in.advancePaid() == 0L) {
                int wNoAdv = config.weightOf(RiskRuleCode.NO_ADVANCE_HIGH_COD);
                if (wNoAdv > 0) {
                    rawScore += wNoAdv;
                    reasons.add(new RiskResponse.Reason(RiskRuleCode.NO_ADVANCE_HIGH_COD, wNoAdv,
                            RiskReasons.noAdvanceHighCod()));
                }
            }
        }

        if (in.openOrders() >= config.openOrdersLimit()) {
            int w = config.weightOf(RiskRuleCode.OPEN_ORDERS);
            if (w > 0) {
                rawScore += w;
                reasons.add(new RiskResponse.Reason(RiskRuleCode.OPEN_ORDERS, w,
                        RiskReasons.openOrders(in.openOrders())));
            }
        }

        if (in.recentReturnDaysAgo() != null) {
            int w = config.weightOf(RiskRuleCode.RECENT_RETURN);
            if (w > 0) {
                rawScore += w;
                reasons.add(new RiskResponse.Reason(RiskRuleCode.RECENT_RETURN, w,
                        RiskReasons.recentReturn(in.recentReturnDaysAgo())));
            }
        }

        RiskFlagType flag = in.flag() == null ? RiskFlagType.NONE : in.flag();
        if (flag == RiskFlagType.REQUIRE_ADVANCE) {
            reasons.add(new RiskResponse.Reason(RiskRuleCode.FLAG_REQUIRE_ADVANCE, 0,
                    RiskReasons.flagRequireAdvance(in.flagReason())));
        } else if (flag == RiskFlagType.BLOCKED) {
            reasons.add(new RiskResponse.Reason(RiskRuleCode.FLAG_BLOCKED, 0,
                    RiskReasons.flagBlocked(in.flagReason())));
        }

        int score = Math.min(100, rawScore);
        RiskLevel level;
        if (flag == RiskFlagType.REQUIRE_ADVANCE || flag == RiskFlagType.BLOCKED) {
            level = RiskLevel.HIGH;
        } else if (score >= config.thresholds().high()) {
            level = RiskLevel.HIGH;
        } else if (score >= config.thresholds().medium()) {
            level = RiskLevel.MEDIUM;
        } else {
            level = RiskLevel.LOW;
        }

        return new RiskResponse(score, level, List.copyOf(reasons), flag, computedAt);
    }

    public static RiskSnapshot toSnapshot(RiskResponse response, AppProperties.Risk config) {
        List<RiskSnapshot.ReasonEntry> entries = response.reasons().stream()
                .map(r -> new RiskSnapshot.ReasonEntry(r.code(), r.weight()))
                .toList();
        return new RiskSnapshot(response.score(), response.level(), entries, response.flag(), rulesVersion(config));
    }

    public static String rulesVersion(AppProperties.Risk config) {
        StringBuilder sb = new StringBuilder();
        sb.append(config.minFinished()).append(':')
                .append(config.highCodAmount()).append(':')
                .append(config.openOrdersLimit()).append(':')
                .append(config.recentReturnDays()).append(':')
                .append(config.thresholds().medium()).append(':')
                .append(config.thresholds().high()).append(':')
                .append(config.rates().rtoHighPercent()).append(':')
                .append(config.rates().rtoMediumPercent()).append(':')
                .append(config.rates().cancelHighPercent());
        for (RiskRuleCode code : RiskRuleCode.SCORED_RULES) {
            sb.append(':').append(code.name()).append('=').append(config.weightOf(code));
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 4);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
