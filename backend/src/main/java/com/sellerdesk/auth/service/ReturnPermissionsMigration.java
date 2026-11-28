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
 * One-time data change for the Returns module (docs/modules/RETURNS.md §8): gives existing users
 * the new {@code RETURN_VIEW} / {@code RETURN_MANAGE} permissions that their role has by default.
 *
 * <p>Why needed: permissions are stored on each user (an owner may change them per person), and
 * {@link Role#defaultPermissions()} is only applied when a user is created or their role changes.
 * Without this, nobody who existed before the Returns module could use it.
 *
 * <p>Runs once: afterwards a marker document in {@code migrations} stops it, so a permission an
 * owner removes later is never added back. {@code $addToSet} makes a second run (two instances
 * starting together) harmless. Users get the new permissions with their next token refresh.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReturnPermissionsMigration {

    static final String MIGRATION_ID = "2026-11-29-return-permissions";
    private static final List<Permission> NEW_PERMISSIONS = List.of(Permission.RETURN_VIEW, Permission.RETURN_MANAGE);

    private final MongoTemplate mongoTemplate;

    @EventListener(ApplicationReadyEvent.class)
    public void run() {
        try {
            if (mongoTemplate.exists(Query.query(Criteria.where("_id").is(MIGRATION_ID)), "migrations")) {
                return;
            }
            long changed = 0;
            for (Role role : Role.values()) {
                for (Permission permission : NEW_PERMISSIONS) {
                    if (role.defaultPermissions().contains(permission)) {
                        changed += mongoTemplate.updateMulti(Query.query(Criteria.where("role").is(role.name())),
                                new Update().addToSet("permissions", permission.name()), User.class).getModifiedCount();
                    }
                }
            }
            mongoTemplate.insert(new Document("_id", MIGRATION_ID).append("at", Instant.now()), "migrations");
            log.info("Migration {}: {} permission grant(s) added", MIGRATION_ID, changed);
        } catch (RuntimeException e) {
            // Never block startup; it runs again on the next start.
            log.warn("Migration {} failed: {}", MIGRATION_ID, e.toString());
        }
    }
}
