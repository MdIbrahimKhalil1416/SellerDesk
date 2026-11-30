package com.sellerdesk.expense.service;

/**
 * Published after an expense of {@code shopId} was created, edited or archived. The profit module
 * listens and stops serving that shop's cached numbers (docs/modules/PROFIT.md §6.3).
 */
public record ExpenseChangedEvent(String shopId) {
}
