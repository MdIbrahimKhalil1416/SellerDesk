package com.sellerdesk.audit.service;

import java.util.Arrays;
import java.util.List;

/**
 * Every audited action across SellerDesk (docs/modules/AUDIT.md §5).
 */
public enum AuditAction {
    // Staff
    STAFF_INVITED("Staff invited", false),
    STAFF_ROLE_CHANGED("Staff role changed", false),
    STAFF_PERMISSIONS_CHANGED("Staff permissions changed", false),
    STAFF_DISABLED("Staff disabled", false),
    STAFF_ENABLED("Staff enabled", false),

    // Shop
    SHOP_SETTINGS_CHANGED("Shop settings changed", false),

    // Product
    PRODUCT_ARCHIVED("Product archived", false),
    VARIANT_PRICE_CHANGED("Variant price changed", false),
    VARIANT_COST_CHANGED("Variant cost changed", false),

    // Inventory
    STOCK_ADJUSTED("Stock adjusted", false),

    // Order
    ORDER_CANCELLED("Order cancelled", false),
    ORDER_BULK_STATUS_CHANGED("Bulk order status changed", false),

    // COD
    SETTLEMENT_CREATED("Settlement created", false),
    COURIER_PAYMENT_RECORDED("Courier payment recorded", false),
    SHIPMENT_FEES_EDITED("Shipment fees edited", false),

    // Expense
    EXPENSE_CREATED("Expense created", false),
    EXPENSE_UPDATED("Expense updated", false),
    EXPENSE_ARCHIVED("Expense archived", false),

    // Risk
    CUSTOMER_RISK_FLAG_SET("Customer risk flag set", false),
    CUSTOMER_RISK_FLAG_CLEARED("Customer risk flag cleared", false),

    // Subscription
    PLAN_UPGRADE_REQUESTED("Plan upgrade requested", false),
    PLAN_CHANGED("Plan changed", false),
    PLAN_EXPIRED("Plan expired", false),

    // Platform
    PLATFORM_SHOP_SUSPENDED("Shop suspended", true),
    PLATFORM_SHOP_ACTIVATED("Shop activated", true),
    PLATFORM_PLAN_CHANGED("Platform plan changed", true),
    PLATFORM_UPGRADE_APPROVED("Upgrade approved", true),
    PLATFORM_UPGRADE_REJECTED("Upgrade rejected", true),
    PLATFORM_ADMIN_SEEDED("Platform admin seeded", true);

    private final String label;
    private final boolean platformOnly;

    AuditAction(String label, boolean platformOnly) {
        this.label = label;
        this.platformOnly = platformOnly;
    }

    public String label() {
        return label;
    }

    public boolean isPlatformOnly() {
        return platformOnly;
    }

    public static List<AuditAction> shopActions() {
        return Arrays.stream(values()).filter(a -> !a.platformOnly).toList();
    }
}
