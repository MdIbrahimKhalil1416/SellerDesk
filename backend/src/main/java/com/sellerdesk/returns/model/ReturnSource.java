package com.sellerdesk.returns.model;

public enum ReturnSource {
    /** Created automatically when the courier reported the shipment {@code RETURNED}. */
    COURIER,
    /** Created by staff. */
    MANUAL
}
