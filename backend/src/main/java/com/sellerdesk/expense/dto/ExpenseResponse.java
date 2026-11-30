package com.sellerdesk.expense.dto;

import com.sellerdesk.expense.model.ExpenseCategory;
import java.time.Instant;
import java.time.LocalDate;

/**
 * An expense as the API shows it (docs/modules/PROFIT.md §7.1). {@code expenseDate} is the Dhaka day.
 */
public record ExpenseResponse(String id, ExpenseCategory category, long amount, LocalDate expenseDate, String note,
                              boolean archived, Instant archivedAt, String archivedByName, String createdByName,
                              Instant createdAt, String updatedByName, Instant updatedAt, long version) {
}
