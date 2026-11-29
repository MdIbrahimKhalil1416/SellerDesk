package com.sellerdesk.analytics.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sellerdesk.analytics.service.AnalyticsRange.Granularity;
import com.sellerdesk.common.error.FieldValidationException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

/** Dhaka days, limits and buckets (docs/modules/ANALYTICS.md §3, §5). */
class AnalyticsRangeTest {

    /** 2026-11-29 01:00 Dhaka = 2026-11-28 19:00 UTC: in UTC it is still the 28th. */
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-28T19:00:00Z"), ZoneOffset.UTC);

    @Test
    void daysAreDhakaDaysBothInclusive() {
        AnalyticsRange r = AnalyticsRange.parse("2026-10-01", "2026-10-31", CLOCK);
        assertThat(r.start()).isEqualTo(Instant.parse("2026-09-30T18:00:00Z"));
        assertThat(r.end()).isEqualTo(Instant.parse("2026-10-31T18:00:00Z"));
        assertThat(r.days()).isEqualTo(31);
    }

    @Test
    void noDatesMeansTheLast30DhakaDaysIncludingToday() {
        AnalyticsRange r = AnalyticsRange.parse(null, null, CLOCK);
        // "Today" is the Dhaka day (the 29th), although UTC is still on the 28th.
        assertThat(r.to()).isEqualTo(LocalDate.of(2026, 11, 29));
        assertThat(r.from()).isEqualTo(LocalDate.of(2026, 10, 31));
    }

    @Test
    void invalidRangesAre400WithTheField() {
        assertField(() -> AnalyticsRange.parse("2026-10-05", null, CLOCK), "to");
        assertField(() -> AnalyticsRange.parse("2026-10-05", "2026-10-04", CLOCK), "from");
        assertField(() -> AnalyticsRange.parse("2026-11-01", "2026-11-30", CLOCK), "to"); // tomorrow in Dhaka
        assertField(() -> AnalyticsRange.parse("2025-11-28", "2026-11-29", CLOCK), "from"); // 367 days
        assertField(() -> AnalyticsRange.parse("2026-13-01", "2026-11-01", CLOCK), "from");
        assertThat(AnalyticsRange.parse("2025-11-29", "2026-11-29", CLOCK).days()).isEqualTo(366);
    }

    @Test
    void dailyBucketsOnlyUpTo92Days() {
        AnalyticsRange.parse("2026-08-30", "2026-11-29", CLOCK).requireFits(Granularity.DAY); // 92
        assertField(() -> AnalyticsRange.parse("2026-08-29", "2026-11-29", CLOCK).requireFits(Granularity.DAY), "granularity");
        AnalyticsRange.parse("2025-11-29", "2026-11-29", CLOCK).requireFits(Granularity.WEEK);
    }

    @Test
    void weeksStartOnSaturdayAndMonthsOnTheFirst() {
        AnalyticsRange oct = AnalyticsRange.parse("2026-10-01", "2026-10-31", CLOCK); // 1 Oct is a Thursday
        assertThat(oct.buckets(Granularity.WEEK)).extracting(LocalDate::toString)
                .containsExactly("2026-09-26", "2026-10-03", "2026-10-10", "2026-10-17", "2026-10-24", "2026-10-31");
        assertThat(oct.buckets(Granularity.DAY)).hasSize(31);
        assertThat(AnalyticsRange.parse("2026-10-15", "2026-11-02", CLOCK).buckets(Granularity.MONTH))
                .extracting(LocalDate::toString).containsExactly("2026-10-01", "2026-11-01");
    }

    @Test
    void onlyTheBucketWithTodayIsPartial() {
        LocalDate today = LocalDate.of(2026, 11, 29);
        assertThat(AnalyticsRange.isPartial(today, Granularity.DAY, today)).isTrue();
        assertThat(AnalyticsRange.isPartial(today.minusDays(1), Granularity.DAY, today)).isFalse();
        assertThat(AnalyticsRange.isPartial(LocalDate.of(2026, 11, 28), Granularity.WEEK, today)).isTrue(); // Saturday
        assertThat(AnalyticsRange.isPartial(LocalDate.of(2026, 11, 1), Granularity.MONTH, today)).isTrue();
    }

    @Test
    void ratesAreIntegerBasisPointsRoundedHalfUp() {
        assertThat(Rates.basisPoints(1, 3)).isEqualTo(3333);
        assertThat(Rates.basisPoints(2, 3)).isEqualTo(6667);
        assertThat(Rates.basisPoints(1, 2)).isEqualTo(5000);
        assertThat(Rates.basisPoints(3, 3)).isEqualTo(10000);
        assertThat(Rates.basisPoints(0, 0)).isNull();
        assertThat(Rates.divideHalfUp(560_000, 5)).isEqualTo(112_000);
        assertThat(Rates.divideHalfUp(5, 2)).isEqualTo(3);
        assertThat(Rates.divideHalfUp(7, 0)).isZero();
    }

    private static void assertField(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, String field) {
        assertThatThrownBy(call).isInstanceOf(FieldValidationException.class)
                .satisfies(e -> assertThat(((FieldValidationException) e).getFieldErrors().get(0).field()).isEqualTo(field));
    }
}
