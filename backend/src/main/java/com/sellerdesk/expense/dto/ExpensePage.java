package com.sellerdesk.expense.dto;

import java.util.List;

/**
 * One page of {@code GET /expenses}: the usual page fields plus {@code totalAmount}, the sum of every
 * expense matching the filter (all pages), in poisha.
 */
public record ExpensePage(List<ExpenseResponse> content, int page, int size, long totalElements, int totalPages,
                          long totalAmount) {

    public ExpensePage {
        content = List.copyOf(content);
    }

    public static ExpensePage of(List<ExpenseResponse> content, int page, int size, long totalElements, long totalAmount) {
        int totalPages = size == 0 ? 0 : (int) ((totalElements + size - 1) / size);
        return new ExpensePage(content, page, size, totalElements, totalPages, totalAmount);
    }
}
