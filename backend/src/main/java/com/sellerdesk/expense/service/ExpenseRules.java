package com.sellerdesk.expense.service;

import com.sellerdesk.common.error.FieldValidationException;
import com.sellerdesk.expense.model.ExpenseCategory;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;

/** Limits and checks of the expense book (docs/modules/PROFIT.md §2, §7.1). */
public final class ExpenseRules {

    public static final ZoneId ZONE = ZoneId.of("Asia/Dhaka");
    /** ৳1 crore. */
    public static final long MAX_AMOUNT = 1_000_000_000L;
    public static final int MAX_NOTE = 500;
    public static final LocalDate EARLIEST = LocalDate.of(2020, 1, 1);

    private ExpenseRules() {
    }

    /** {@code YYYY-MM-DD} → the Dhaka day; not in the future, not before 2020. 400 on {@code field} otherwise. */
    public static LocalDate expenseDay(String text, String field, Clock clock) {
        LocalDate day;
        try {
            day = LocalDate.parse(text.trim());
        } catch (DateTimeParseException e) {
            throw new FieldValidationException(field, "must be a date like 2026-11-15");
        }
        if (day.isAfter(LocalDate.now(clock.withZone(ZONE)))) {
            throw new FieldValidationException(field, "must not be in the future");
        }
        if (day.isBefore(EARLIEST)) {
            throw new FieldValidationException(field, "must not be before " + EARLIEST);
        }
        return day;
    }

    /** What is stored: the instant of 00:00 Dhaka on that day. */
    public static Instant startOf(LocalDate day) {
        return day.atStartOfDay(ZONE).toInstant();
    }

    public static LocalDate dhakaDay(Instant instant) {
        return instant.atZone(ZONE).toLocalDate();
    }

    /** Trimmed; blank → {@code null}. */
    public static String text(String value) {
        if (value == null) {
            return null;
        }
        String t = value.trim();
        return t.isEmpty() ? null : t;
    }

    public static void requireNoteForOther(ExpenseCategory category, String note) {
        if (category == ExpenseCategory.OTHER && note == null) {
            throw new FieldValidationException("note", "is required for OTHER");
        }
    }
}
