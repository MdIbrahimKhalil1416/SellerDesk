package com.sellerdesk.cod.model;

/**
 * Where a settlement stands (docs/modules/COD.md §4). {@code PENDING}, {@code PARTIAL} and
 * {@code SETTLED} always follow from the amounts; {@code DISPUTED} and {@code VOID} are set by a
 * person.
 */
public enum SettlementStatus {
    /** No payment recorded yet. */
    PENDING,
    /** Some money arrived, less than expected. */
    PARTIAL,
    /** Received at least the expected amount (more shows as a positive difference). */
    SETTLED,
    /** Someone disagrees with the courier's numbers; resolved by hand. */
    DISPUTED,
    /** Created by mistake (no payments); its shipments went back to OPEN. */
    VOID
}
