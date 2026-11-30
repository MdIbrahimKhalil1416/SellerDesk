package com.sellerdesk.expense.service;

import com.sellerdesk.common.error.BusinessRuleException;
import com.sellerdesk.common.error.ResourceNotFoundException;
import org.springframework.dao.OptimisticLockingFailureException;

/** Error codes of the expense book (docs/modules/PROFIT.md §7.3). */
public final class ExpenseErrors {

    public static final String NOT_FOUND = "NOT_FOUND";
    public static final String EXPENSE_ARCHIVED = "EXPENSE_ARCHIVED";
    public static final String REQUEST_ID_REUSED = "REQUEST_ID_REUSED";

    private ExpenseErrors() {
    }

    /** Unknown <b>or of another shop</b>: the two look the same. */
    public static ResourceNotFoundException notFound() {
        return new ResourceNotFoundException(NOT_FOUND, "Expense not found");
    }

    public static BusinessRuleException archived() {
        return new BusinessRuleException(EXPENSE_ARCHIVED, "This expense is archived and cannot be changed");
    }

    public static BusinessRuleException requestIdReused() {
        return new BusinessRuleException(REQUEST_ID_REUSED,
                "This requestId was already used for a different expense. Send a new requestId");
    }

    /** Handled globally as {@code 409 CONCURRENT_MODIFICATION}. */
    public static OptimisticLockingFailureException staleVersion() {
        return new OptimisticLockingFailureException("Expense was changed by someone else");
    }
}
