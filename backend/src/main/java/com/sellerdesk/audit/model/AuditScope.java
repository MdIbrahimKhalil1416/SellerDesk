package com.sellerdesk.audit.model;

/** Who initiated the audited action: a tenant shop or the platform operator. */
public enum AuditScope {
    SHOP,
    PLATFORM
}
