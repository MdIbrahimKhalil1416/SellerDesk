package com.sellerdesk.expense.dto;

import com.sellerdesk.expense.model.ExpenseCategory;
import com.sellerdesk.expense.service.ExpenseRules;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code PATCH /expenses/{id}}: only the fields sent change; {@code note: ""} clears the
 * note. Not possible once archived.
 *
 * @param version the version the form loaded; a stale one → 409 CONCURRENT_MODIFICATION
 */
public record UpdateExpenseRequest(
        ExpenseCategory category,
        @Min(1) @Max(ExpenseRules.MAX_AMOUNT) Long amount,
        @Size(max = 10) String expenseDate,
        @Size(max = ExpenseRules.MAX_NOTE) String note,
        @NotNull Long version) {
}
