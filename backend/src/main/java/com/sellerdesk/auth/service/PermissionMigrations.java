package com.sellerdesk.auth.service;

import com.sellerdesk.auth.model.User;
import com.sellerdesk.common.security.Permission;
import com.sellerdesk.common.security.Role;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * One-time data changes that give existing users a new module's permissions, as far as their role
 * has them by default (docs/modules/RETURNS.md §8, docs/modules/COD.md §7).
 *
 * <p>Why needed: permissions are stored on each user (an owner may change them per person), and
 * {@link Role#defaultPermissions()} is only applied when a user is created or their role changes.
 * Without this, nobody who existed before a module could use it.
 *
 * <p>Each grant runs once: afterwards a marker document in {@code migrations} stops it, so a
 * permission an owner removes later is never added back. {@code $addToSet} makes a second run (two
 * instances starting together) harmless. Users get the new permissions with their next token refresh.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PermissionMigrations {

    /** A marker id and the permissions it grants. Append new ones; never change or remove old ones. */
    record Grant(String id, List<Permission> permissions) {
    }

    static final List<Grant> GRANTS = List.of(
            new Grant("2026-11-29-return-permissions", List.of(Permission.RETURN_VIEW, Permission.RETURN_MANAGE)),
            new Grant("2026-11-29-cod-permissions", List.of(Permission.COD_VIEW, Permission.COD_MANAGE)),
            new Grant("2026-11-29-analytics-permissions", List.of(Permission.ANALYTICS_VIEW)),
            new Grant("2026-11-30-profit-permissions", List.of(Permission.PROFIT_VIEW, Permission.EXPENSE_MANAGE)));

    private final MongoTemplate mongoTemplate;

    @EventListener(ApplicationReadyEvent.class)
    public void run() {
        for (Grant grant : GRANTS) {
            apply(grant);
        }
    }

    private void apply(Grant grant) {
        try {
            if (mongoTemplate.exists(Query.query(Criteria.where("_id").is(grant.id())), "migrations")) {
                return;
            }
            long changed = 0;
            for (Role role : Role.values()) {
                for (Permission permission : grant.permissions()) {
                    if (role.defaultPermissions().contains(permission)) {
                        changed += mongoTemplate.updateMulti(Query.query(Criteria.where("role").is(role.name())),
                                new Update().addToSet("permissions", permission.name()), User.class).getModifiedCount();
                    }
                }
            }
            mongoTemplate.insert(new Document("_id", grant.id()).append("at", Instant.now()), "migrations");
            log.info("Migration {}: {} permission grant(s) added", grant.id(), changed);
        } catch (RuntimeException e) {
            // Never block startup; it runs again on the next start.
            log.warn("Migration {} failed: {}", grant.id(), e.toString());
        }
    }
}
