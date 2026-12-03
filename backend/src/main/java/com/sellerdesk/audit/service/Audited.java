package com.sellerdesk.audit.service;

import java.lang.annotation.ElementType;
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a public service method to emit an append-only {@link com.sellerdesk.audit.model.AuditLog}
 * entry after successful completion and transaction commit (docs/modules/AUDIT.md §4).
 *
 * <p>Only whitelisted SpEL expressions are evaluated (never raw method arguments or return values).
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Repeatable(Audited.List.class)
public @interface Audited {

    AuditAction action();

    String targetType();

    /** SpEL over args and {@code #result}, e.g. {@code "#id"} or {@code "#result.id()"}. */
    String targetId() default "";

    /** Optional SpEL returning a short human-readable summary. */
    String summary() default "";

    /** Optional {@code "key=SpEL"} pairs, redacted before storage. */
    String[] details() default {};

    /** Optional boolean SpEL guard; if blank, always audited on normal return. */
    String condition() default "";

    /**
     * Optional SpEL for target {@code shopId}, used <b>only</b> for {@code PLATFORM_*} actions
     * where {@code TenantContext} is null. Shop actions always take {@code shopId} from
     * {@code TenantContext}.
     */
    String shopId() default "";

    @Target(ElementType.METHOD)
    @Retention(RetentionPolicy.RUNTIME)
    @interface List {
        Audited[] value();
    }
}
