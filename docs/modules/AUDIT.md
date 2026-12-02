# Audit Log module — Design (Phase 3)

Status: **design only** (2026-12-03). Not built yet.

Related: `SECURITY.md` (roles, permissions), `ARCHITECTURE.md`, `SCHEMA.md` §1 and §10,
`PLATFORM.md` (platform actions are audited too), `RISK.md` and `SUBSCRIPTION.md` (they add audited
actions).

---

## 1. Purpose

Answer "who did what, when, to which record" for important actions in a shop: staff and permission
changes, money changes, cancellations, stock corrections, settings, plan changes and platform admin
actions. The shop owner can read the log of their own shop. The log is **append-only**: nobody can
edit or delete an entry through the application; old entries expire by a TTL.

Not a goal: a full change history of every field (order `statusHistory` and `stock_movements`
already do that for their own data), request logging, or security monitoring.

## 2. Decisions (and why)

| Decision | Why |
|----------|-----|
| A custom annotation `@Audited` on **service methods**, handled by one Spring AOP `@Around` aspect `AuditAspect`. | One line per audited action, no copy-paste logging code in services. Service methods (not controllers) also catch actions started by jobs or webhooks. |
| The aspect writes the entry **only after the method returned normally and the surrounding transaction committed**. | A rolled-back operation must leave no log. An exception = no log. |
| The write runs **asynchronously** on a small bounded executor, and **every** audit error is caught and logged as a warning. | Audit must never break or slow the main operation. The HTTP response does not wait for the audit insert. |
| **No automatic capture of method arguments or return values.** The annotation names the few fields to store with SpEL expressions, and a redaction filter removes anything that looks secret. | Arguments may contain passwords, tokens, OTPs. Whitelisting is the only safe default. |
| Collection `audit_logs`, insert-only repository (no `save` of an existing id, no `delete`). | Append-only by construction. |
| TTL via a per-document `expiresAt` field; retention from a property. | Changing the property affects new entries without rebuilding the TTL index. |
| Viewer: owner only, paginated, newest first. | Audit data shows staff behaviour; staff must not read it. |

## 3. Data model: `audit_logs`

Owner: new feature package `com.sellerdesk.audit`. Tenant-owned (except platform entries, §3.2).

| Field | Type | Req | Notes |
|-------|------|-----|-------|
| `_id` | ObjectId | Y | |
| `shopId` | ObjectId | N | the shop the action belongs to. From `TenantContext` for shop actions; for platform actions the **target** shop id (from the platform service, never from the request body); `null` for platform actions with no shop (e.g. platform login) |
| `scope` | String | Y | `SHOP` or `PLATFORM` |
| `action` | String | Y | `AuditAction` enum name, e.g. `EXPENSE_ARCHIVED` (§5) |
| `targetType` | String | Y | `ORDER`, `PRODUCT`, `VARIANT`, `STAFF`, `SHOP`, `EXPENSE`, `CUSTOMER`, `SETTLEMENT`, `SUBSCRIPTION`, ... |
| `targetId` | String | N | id of the changed record |
| `actorId` | ObjectId | Y | user id, or `SystemActor` id for jobs and webhooks |
| `actorName` | String | Y | snapshot of the name |
| `actorRole` | String | N | `SHOP_OWNER`, `PLATFORM_ADMIN`, ...; `null` for system actors |
| `summary` | String | N | ≤ 200 chars, human text, e.g. `"Order SD-1042 cancelled"` |
| `details` | Map<String,String> | N | ≤ 20 keys, each value ≤ 200 chars, after redaction (§6) |
| `ip` | String | N | client IP of the HTTP request (`X-Forwarded-For` first hop on Render), `null` for jobs |
| `createdAt` | Date | Y | server clock (`Clock` bean) |
| `expiresAt` | Date | Y | `createdAt + retention` |

No `version`, no `updatedAt`: entries never change.

### 3.1 Indexes

All query indexes start with `shopId`:
- `{ shopId: 1, createdAt: -1, _id: -1 }`: default viewer list.
- `{ shopId: 1, action: 1, createdAt: -1, _id: -1 }`: filter by action.
- `{ shopId: 1, actorId: 1, createdAt: -1, _id: -1 }`: filter by staff member.
- `{ shopId: 1, targetType: 1, targetId: 1, createdAt: -1 }`: history of one record.
- `{ expiresAt: 1 }` with `expireAfterSeconds: 0` (**TTL**). Documented exception to "starts with
  `shopId`": MongoDB TTL indexes must be single-field, and this index is never used for queries.

### 3.2 Platform entries

Platform actions (`PLATFORM.md`) get `scope = PLATFORM`. The shop owner viewer shows **only**
`scope = SHOP` entries of their shop. Platform entries are read only through
`GET /api/v1/platform/audit-logs` (`PLATFORM.md`).

## 4. The annotation and the aspect

```java
@Target(METHOD) @Retention(RUNTIME)
public @interface Audited {
    AuditAction action();
    String targetType();
    String targetId() default "";          // SpEL over args and result: "#id", "#result.id()"
    String summary() default "";           // SpEL template, optional
    String[] details() default {};         // "key=SpEL", e.g. "status=#request.status()"
}
```

`AuditAspect` (`@Aspect @Component`, in `com.sellerdesk.audit.service`):

1. `@Around("@annotation(audited)")`.
2. `Object result = pjp.proceed();` If it throws, rethrow **unchanged** and write nothing.
3. Build the entry **on the calling thread** (needs `TenantContext`, `SecurityContext`, request IP):
   evaluate SpEL with a `StandardEvaluationContext` that exposes only args (by name), `#result`;
   any SpEL error → the field is left empty and a warning is logged (the action still succeeds).
4. Redact (§6).
5. If `TransactionSynchronizationManager.isSynchronizationActive()` → register a
   `TransactionSynchronization.afterCommit()` that submits the entry. Otherwise (the method
   already committed its own `TransactionRunner` transaction, or had none) → submit now.
6. Submit = `auditExecutor.execute(() -> auditWriter.insert(entry))`. `auditExecutor`: 1–2 threads,
   queue 1,000; when full the entry is **dropped**, a warning is logged and the counter
   `audit.dropped` (Micrometer) goes up. Never `CallerRunsPolicy` (that would slow the request).
7. `AuditWriter.insert` catches every exception → `log.warn("Audit write failed: {}", action)`
   (no details, no args) and counter `audit.write.failed`.
8. Return `result`.

Notes for the implementer:
- Spring AOP proxies: `@Audited` works only on **public** methods called **from another bean**. A
  self-call inside the same class is not intercepted. Put `@Audited` on the public service method
  the controller calls.
- Order with `@Transactional`: if a method has both, the aspect must run **outside** the transaction
  advice (`@Order(Ordered.LOWEST_PRECEDENCE - 1)` is wrong; use `@Order(Ordered.HIGHEST_PRECEDENCE + 10)`
  so the aspect wraps the transaction). After `proceed()` the transaction is committed; step 5 then
  submits directly. Most services use `TransactionRunner`, which commits before the method returns.
- Needs `spring-boot-starter-aop` in `backend/pom.xml` if not already present (check first).

## 5. Initial audited actions (`AuditAction` enum)

| Module | Actions |
|--------|---------|
| staff | `STAFF_INVITED`, `STAFF_ROLE_CHANGED`, `STAFF_PERMISSIONS_CHANGED`, `STAFF_DISABLED`, `STAFF_ENABLED` |
| shop | `SHOP_SETTINGS_CHANGED` |
| product | `PRODUCT_ARCHIVED`, `VARIANT_PRICE_CHANGED`, `VARIANT_COST_CHANGED` |
| inventory | `STOCK_ADJUSTED` |
| order | `ORDER_CANCELLED`, `ORDER_BULK_STATUS_CHANGED` |
| cod | `SETTLEMENT_CREATED`, `COURIER_PAYMENT_RECORDED`, `SHIPMENT_FEES_EDITED` |
| expense | `EXPENSE_CREATED`, `EXPENSE_UPDATED`, `EXPENSE_ARCHIVED` |
| risk (`RISK.md`) | `CUSTOMER_RISK_FLAG_SET`, `CUSTOMER_RISK_FLAG_CLEARED` |
| subscription (`SUBSCRIPTION.md`) | `PLAN_UPGRADE_REQUESTED`, `PLAN_CHANGED`, `PLAN_EXPIRED` |
| platform (`PLATFORM.md`) | `PLATFORM_SHOP_SUSPENDED`, `PLATFORM_SHOP_ACTIVATED`, `PLATFORM_PLAN_CHANGED`, `PLATFORM_UPGRADE_APPROVED`, `PLATFORM_UPGRADE_REJECTED`, `PLATFORM_ADMIN_SEEDED` |

Adding an action = one enum constant + one annotation. Login success / failure is **not** audited in
this phase (high volume; `LoginAttemptLimiter` already handles abuse).

## 6. Secrets: never stored

- Only fields named in `@Audited.details` are stored. Never put a password, token, OTP, secret,
  hash, cookie, API key or full request body there.
- Redaction filter (`AuditRedactor`, defence in depth): any detail whose **key** matches
  `(?i).*(password|passwd|secret|token|otp|hash|cookie|authorization|apikey|api_key).*` is replaced
  by `"[REDACTED]"`; any **value** that looks like a JWT (`eyJ...` with two dots) or a bcrypt hash
  (`$2a$`/`$2b$`) is replaced too.
- `details` values are truncated to 200 chars; at most 20 keys.
- The aspect never logs argument values, even at debug level.

## 7. Endpoints

Base `/api/v1`. Shop from the JWT.

| Method | Path | Permission | Query → response |
|--------|------|------------|------------------|
| GET | `/audit-logs` | `SHOP_OWNER` role only | `?from&to (YYYY-MM-DD, Dhaka, ≤ 366 days, default last 30 days)&action&actorId&targetType&targetId&page&size (≤ 100, default 50)` → `PageResponse<AuditLogResponse>`, `createdAt` desc, `_id` desc |
| GET | `/audit-logs/actions` | `SHOP_OWNER` | list of `AuditAction` names + labels (for the filter) |

`AuditLogResponse {id, action, targetType, targetId, actorId, actorName, actorRole, summary,
details, createdAt}`. `ip` is **not** returned to the shop owner (returned only on the platform
viewer). No POST, PUT, PATCH or DELETE exists.

Errors: non-owner staff → `403 FORBIDDEN`; `PLATFORM_ADMIN` → `403`; bad range → `400
VALIDATION_FAILED`; no token → `401`. An `actorId` or `targetId` of another shop simply returns an
empty page (filters only ever add conditions to `shopId`).

## 8. Rules

1. `shopId` of a SHOP entry comes from `TenantContext` at the time of the action, never from args.
2. Every repository query has `shopId` first (`TenantCriteria`), plus `scope = SHOP` for the owner viewer.
3. The repository exposes only `insert(AuditLog)` and query methods. No `save`, no `delete*`.
4. Exception or rollback → no entry.
5. Audit failure never changes the result, status code or latency of the main call.
6. Retention: `expiresAt = createdAt + sellerdesk.audit.retention` (default `P365D`, minimum `P30D`;
   a smaller value fails startup validation).

## 9. Failure handling

| Failure | Behaviour |
|---------|-----------|
| Audited method throws | exception unchanged, no entry |
| Outer transaction rolls back after method returned | `afterCommit` never runs, no entry |
| SpEL expression fails | entry written without that field, warning logged |
| Mongo insert fails / times out | warning + `audit.write.failed` counter; main call already returned |
| Executor queue full | entry dropped, warning + `audit.dropped` counter |
| App crashes between commit and insert | entry lost (accepted, §12) |

## 10. Configuration (`application.yml`)

```yaml
sellerdesk:
  audit:
    enabled: ${AUDIT_ENABLED:true}        # false = aspect is a no-op (emergency switch)
    retention: ${AUDIT_RETENTION:P365D}   # ISO-8601 duration, >= P30D
    queue-capacity: 1000
```

New env variables (names only): `AUDIT_ENABLED` (optional), `AUDIT_RETENTION` (optional). Both have
defaults; nothing must be set on Render.

## 11. Test plan

Unit (`AuditAspectTest`, `AuditRedactorTest`, with a direct executor):
- Successful call → one entry with action, target id from SpEL, actor, shopId from `TenantContext`.
- Method throws → no entry, the same exception reaches the caller.
- Inside a transaction that rolls back after the method → no entry; commits → one entry.
- Writer throws → caller still gets the normal result; `audit.write.failed` incremented.
- Queue full → entry dropped, caller not blocked.
- SpEL error → entry without that field.
- Redaction: keys `password`, `newPassword`, `refreshToken`, `otp`, `apiKey` → `[REDACTED]`; a JWT
  value and a bcrypt value → `[REDACTED]`; values truncated to 200; max 20 keys.
- `retention` below `P30D` → configuration validation fails.

Integration (`AuditIntegrationTest extends MongoIntegrationTestBase`):
- Archive an expense through the API → entry visible on `GET /audit-logs` (use an awaiting helper,
  the write is async).
- A failing archive (another shop's id → `404`) → no entry.
- TTL index exists with `expireAfterSeconds: 0`; `expiresAt = createdAt + retention`.
- Repository has no update/delete method (compile-time; a reflection test lists its methods).
- Owner `200`; moderator, packer, accountant `403`; admin `403`; no token `401`.
- `ip` not in the owner response.
- Latency: the audited endpoint does not wait for the insert (writer blocked on a latch → response
  still returns).

`TenantIsolationTest` → `@Nested class AuditLogs`:
- Shop B's entries never appear in shop A's list, with every filter (including B's `actorId` and
  `targetId` → empty page, not `403`).
- A `shopId` query parameter is ignored.
- A PLATFORM entry about shop A is not shown to shop A's owner.

## 12. Assumptions

1. "Owner-only" = role `SHOP_OWNER`; no new grantable permission (so it cannot be given to staff by
   mistake). Implement with `@PreAuthorize("hasRole('SHOP_OWNER')")` if
   `AppUserDetails.toAuthorities` adds `ROLE_<role>`; otherwise check `CurrentUser` role in the
   service and throw `AccessDeniedException`.
2. Losing an entry if the JVM dies in the milliseconds after commit is acceptable (no outbox). A
   transactional outbox would be needed for legal-grade audit; not in scope.
3. Async executor: a new bean `auditExecutor` in `common/config/AsyncConfig`, separate from the
   mail executor, so slow SMTP never delays audit and the other way round.
4. Viewer date range uses Asia/Dhaka days like every other report.
5. Client IP is stored for platform investigation but never shown to shop owners.
6. Login events are out of scope for this phase.

## 13. Files and classes to reuse

Backend (existing):
- `common/security/TenantContext`, `CurrentUser`, `AppUserDetails`, `SystemActor`,
  `SystemActorScope`, `TenantCriteria`.
- `common/config/AsyncConfig` (add `auditExecutor`), `AppProperties` (add `Audit` record),
  `ClockConfig` (`Clock` bean for `createdAt`).
- `common/transaction/TransactionRunner` (understand when the commit happens).
- `common/dto/PageResponse`, `common/error/*`, `GlobalExceptionHandler`.
- Analytics `AnalyticsRange` for `from`/`to` parsing in Dhaka.
- Tests: `testsupport/MongoIntegrationTestBase`, `TenantIsolationTest`.

Backend (new): `com.sellerdesk.audit.{controller.AuditLogController, service.{Audited, AuditAction,
AuditAspect, AuditRedactor, AuditWriter, AuditLogService}, repository.AuditLogRepository,
dto.AuditLogResponse, model.AuditLog}`.

Frontend (new): `api/audit.ts`, `features/audit/AuditLogPage.tsx` (owner-only route via
`routes/RequirePermission.tsx` or an owner check), built only from `components/ui` (`Table`,
`Select`, `DateRangePicker`, `Pagination`, `EmptyState`, `Skeleton`, `Alert`, `PageHeader`). Link in
the settings area of the sidebar, shown only to owners.

Docs to update when built: `API.md`, `SCHEMA.md` (`audit_logs`), `SECURITY.md` (audit section).
