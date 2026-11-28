package com.sellerdesk.returns.model;

/**
 * Where a return stands (docs/modules/RETURNS.md §3).
 *
 * <pre>
 * EXPECTED ──receive──► RECEIVED ──close──► CLOSED
 *     └──────────── close (note required) ────┘
 * </pre>
 */
public enum ReturnStatus {
    /** We know it is coming back; nothing restocked yet. */
    EXPECTED,
    /** Staff opened the parcel and recorded each item's condition; restockable units are back on the shelf. */
    RECEIVED,
    /** Final: the return shipping loss is settled, nothing can change any more. */
    CLOSED
}
