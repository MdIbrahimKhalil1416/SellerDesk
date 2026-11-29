package com.sellerdesk.analytics.service;

import com.sellerdesk.common.error.FieldValidationException;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A date range of Dhaka days (docs/modules/ANALYTICS.md §3).
 *
 * <p>Dates are stored in MongoDB as UTC instants; a seller means Dhaka days. {@code from} and
 * {@code to} are both inclusive and become the instants {@code [from 00:00 Dhaka, to + 1 day 00:00
 * Dhaka)}. Dhaka is UTC+6 all year (no daylight saving), but the zone rules are used anyway.
 *
 * @param start inclusive UTC instant (start of {@code from} in Dhaka)
 * @param end   exclusive UTC instant (start of the day after {@code to} in Dhaka)
 */
public record AnalyticsRange(LocalDate from, LocalDate to, Instant start, Instant end) {

    public static final ZoneId ZONE = ZoneId.of("Asia/Dhaka");
    /** Bangladesh: many calendars start the week on Saturday (the weekend is Friday–Saturday). */
    public static final DayOfWeek WEEK_START = DayOfWeek.SATURDAY;
    public static final int MAX_DAYS = 366;
    public static final int MAX_DAILY_DAYS = 92;
    public static final int DEFAULT_DAYS = 30;

    public enum Granularity {
        DAY, WEEK, MONTH;

        /** The {@code unit} of MongoDB's {@code $dateTrunc}. */
        public String mongoUnit() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /**
     * Parses and validates {@code from} / {@code to} (both or neither; neither = the last 30 Dhaka
     * days including today). 400 with the field on any problem.
     */
    public static AnalyticsRange parse(String from, String to, Clock clock) {
        LocalDate today = LocalDate.now(clock.withZone(ZONE));
        boolean hasFrom = from != null && !from.isBlank();
        boolean hasTo = to != null && !to.isBlank();
        if (hasFrom != hasTo) {
            throw new FieldValidationException(hasFrom ? "to" : "from", "send both from and to, or neither");
        }
        LocalDate f = hasFrom ? date(from, "from") : today.minusDays(DEFAULT_DAYS - 1L);
        LocalDate t = hasTo ? date(to, "to") : today;
        if (f.isAfter(t)) {
            throw new FieldValidationException("from", "must not be after to");
        }
        if (t.isAfter(today)) {
            throw new FieldValidationException("to", "must not be in the future");
        }
        if (days(f, t) > MAX_DAYS) {
            throw new FieldValidationException("from", "the range can be at most " + MAX_DAYS + " days");
        }
        return new AnalyticsRange(f, t, f.atStartOfDay(ZONE).toInstant(), t.plusDays(1).atStartOfDay(ZONE).toInstant());
    }

    /** Daily buckets only for short ranges (a readable chart, a bounded result). */
    public void requireFits(Granularity granularity) {
        if (granularity == Granularity.DAY && days(from, to) > MAX_DAILY_DAYS) {
            throw new FieldValidationException("granularity", "day is possible for at most " + MAX_DAILY_DAYS
                    + " days; use week or month");
        }
    }

    public long days() {
        return days(from, to);
    }

    /** The first day of the bucket that {@code day} falls into. */
    public static LocalDate bucketStart(LocalDate day, Granularity granularity) {
        return switch (granularity) {
            case DAY -> day;
            case WEEK -> day.with(TemporalAdjusters.previousOrSame(WEEK_START));
            case MONTH -> day.withDayOfMonth(1);
        };
    }

    /** Every bucket start from the bucket of {@code from} to the bucket of {@code to}, in order. */
    public List<LocalDate> buckets(Granularity granularity) {
        List<LocalDate> result = new ArrayList<>();
        for (LocalDate d = bucketStart(from, granularity); !d.isAfter(to); d = next(d, granularity)) {
            result.add(d);
        }
        return result;
    }

    /** True if the bucket starting at {@code start} has not ended yet (it contains today). */
    public static boolean isPartial(LocalDate start, Granularity granularity, LocalDate today) {
        return !today.isBefore(start) && today.isBefore(next(start, granularity));
    }

    public static Instant startOf(LocalDate day) {
        return day.atStartOfDay(ZONE).toInstant();
    }

    public static LocalDate dhakaDay(Instant instant) {
        return instant.atZone(ZONE).toLocalDate();
    }

    private static LocalDate next(LocalDate d, Granularity granularity) {
        return switch (granularity) {
            case DAY -> d.plusDays(1);
            case WEEK -> d.plusWeeks(1);
            case MONTH -> d.plusMonths(1);
        };
    }

    private static long days(LocalDate from, LocalDate to) {
        return ChronoUnit.DAYS.between(from, to) + 1;
    }

    private static LocalDate date(String text, String field) {
        try {
            return LocalDate.parse(text.trim());
        } catch (DateTimeParseException e) {
            throw new FieldValidationException(field, "must be a date like 2026-11-05");
        }
    }
}
