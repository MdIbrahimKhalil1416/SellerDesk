package com.sellerdesk.audit.dto;

import com.sellerdesk.audit.service.AuditAction;

/** Action option for the audit log filter dropdown. */
public record AuditActionOption(AuditAction action, String label) {
}
