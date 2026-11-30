package com.sellerdesk.expense.dto;

import com.sellerdesk.expense.model.ExpenseCategory;
import com.sellerdesk.expense.service.ExpenseRules;
import com.sellerdesk.order.service.OrderRules;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /expenses}. A {@code shopId} in the body is ignored (unknown field).
 *
 * @param requestId   a new UUID per form; the same one again returns the first expense
 * @param amount      poisha
 * @param expenseDate Dhaka day {@code YYYY-MM-DD}, not in the future
 * @param note        required for {@code OTHER}
 */
public record CreateExpenseRequest(
        @NotNull @Pattern(regexp = OrderRules.UUID_REGEX, message = "must be a UUID") String requestId,
        @NotNull ExpenseCategory category,
        @Schema(example = "150000") @NotNull @Min(1) @Max(ExpenseRules.MAX_AMOUNT) Long amount,
        @Schema(example = "2026-11-15") @NotBlank @Size(max = 10) String expenseDate,
        @Size(max = ExpenseRules.MAX_NOTE) String note) {
}
