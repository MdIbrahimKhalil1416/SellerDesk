package com.sellerdesk.returns.service;

import com.sellerdesk.common.error.FieldValidationException;
import com.sellerdesk.order.service.OrderRules;
import com.sellerdesk.returns.model.ReturnReason;
import com.sellerdesk.returns.model.ReturnStatus;

/** Limits and small rules of the Returns module (docs/modules/RETURNS.md §6–7). */
public final class ReturnRules {

    public static final int MAX_ITEMS = 50;
    public static final int MAX_NOTES = 1000;
    /** ৳5,000 in poisha, same cap as a delivery charge. */
    public static final long MAX_LOSS = 500_000L;

    private ReturnRules() {
    }

    /** {@code OTHER} says nothing by itself, so it needs a note. */
    public static void requireNotesForOther(ReturnReason reason, String notes) {
        if (reason == ReturnReason.OTHER && notes == null) {
            throw new FieldValidationException("notes", "is required when reason is OTHER");
        }
    }

    /** Status machine (docs/modules/RETURNS.md §3): {@code EXPECTED → RECEIVED → CLOSED}, {@code EXPECTED → CLOSED}. */
    public static boolean canReceive(ReturnStatus status) {
        return status == ReturnStatus.EXPECTED;
    }

    public static boolean canClose(ReturnStatus status) {
        return status == ReturnStatus.EXPECTED || status == ReturnStatus.RECEIVED;
    }

    public static boolean canEdit(ReturnStatus status) {
        return status != ReturnStatus.CLOSED;
    }

    /** Trimmed text, {@code null} when blank. */
    public static String text(String value) {
        return OrderRules.text(value);
    }

    /** History note on the order: {@code "Customer refused: parcel torn"}, at most 500 characters. */
    public static String historyNote(ReturnReason reason, String notes) {
        String note = notes == null ? reason.label() : reason.label() + ": " + notes;
        return note.length() <= OrderRules.MAX_REASON ? note : note.substring(0, OrderRules.MAX_REASON - 1) + "…";
    }
}
