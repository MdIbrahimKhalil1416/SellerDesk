package com.sellerdesk.returns.service;

/**
 * A return was received (its condition recorded, restockable units back on the shelf). Published
 * inside the receive transaction; after-commit listeners get it only if that commits
 * (docs/modules/NOTIFICATIONS.md §3).
 *
 * @param shopId from our own return record
 * @param restockable units back on the shelf; {@code damaged} and {@code missing} were not restocked
 */
public record ReturnReceivedEvent(String shopId, String returnId, String orderId, String orderNumber,
                                  int restockable, int damaged, int missing) {
}
