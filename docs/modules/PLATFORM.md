# Platform Admin module — Design (Phase 3)

Status: **design only** (2026-12-03). Not built yet. `SCOPE.md` §"Platform admin seeding" and
`SECURITY.md` §3 already describe the single `PLATFORM_ADMIN` user; this doc builds it.

Related: `SECURITY.md`, `SUBSCRIPTION.md` (plans, upgrade approval), `AUDIT.md` (every action
audited), `ARCHITECTURE.md` (env variables).

---

## 1. Purpose

Let the SellerDesk operator run the platform: see all shops, suspend and re-activate a shop, change
a shop's plan, approve or reject upgrade requests and see platform-wide statistics. This is the
**only deliberately cross-tenant code** in the application, and it is fenced off in its own
package, URL prefix and role.

## 2. Decisions (and why)

| Decision | Why |
|----------|-----|
| One `PLATFORM_ADMIN` user **seeded idempotently at startup** from `PLATFORM_ADMIN_EMAIL` and `PLATFORM_ADMIN_PASSWORD`. | No public path can create the role. Missing variables = no admin, just a warning. |
| All endpoints under `/api/v1/platform/**` in separate controllers in `com.sellerdesk.platform`. | Easy to review and to fence: one URL rule, one role, one package. |
| Double fence: `SecurityConfig` rule `"/api/v1/platform/**" → hasRole("PLATFORM_ADMIN")` **and** class-level `@PreAuthorize("hasRole('PLATFORM_ADMIN')")` on every platform controller. | A missing annotation on a new controller is still covered by the URL rule, and the other way round. |
| Platform repositories are separate (`platform.repository.*`) and the **only** repositories allowed to query tenant collections without `shopId`. | Keeps the multi-tenancy rule checkable: any other cross-shop query is a bug. |
| Suspend = `shops.status = SUSPENDED` **plus** `$inc tokenVersion` on every user of the shop. | Existing access tokens die at once (the JWT filter already compares `tokenVersion`), and login / refresh check the shop status. |
| Every platform write is audited (`scope = PLATFORM`). | Platform power must be traceable. |
| `PLATFORM_ADMIN` keeps `403` on every shop endpoint (unchanged). | It has no `shopId` and no shop permissions. |

## 3. Seeding the admin

`PlatformAdminSeeder` (`ApplicationRunner`, `com.sellerdesk.platform.service`):

1. Read `sellerdesk.platform.admin-email` (`${PLATFORM_ADMIN_EMAIL:}`) and
   `sellerdesk.platform.admin-password` (`${PLATFORM_ADMIN_PASSWORD:}`).
2. Either empty → `log.warn("Platform admin not seeded: PLATFORM_ADMIN_EMAIL or PLATFORM_ADMIN_PASSWORD is not set")`
   and return. Never fail startup.
3. Password shorter than 12 characters → warn ("too short, not seeded") and return.
4. Normalize the email (`Normalize` util, lowercase, trim).
5. A user with that email exists:
   - role `PLATFORM_ADMIN` → do nothing (idempotent). The password is **not** reset on every start.
   - any other role → `log.error("PLATFORM_ADMIN_EMAIL belongs to a shop user; not seeded")`, do
     nothing. Never convert a shop user.
6. Otherwise insert `User {email, passwordHash: passwordEncoder.encode(pw), role: PLATFORM_ADMIN,
   shopId: null, permissions: [], status: ACTIVE, tokenVersion: 0}`. A duplicate-key error (second
   instance started at the same time) = already done.
7. Log only `"Platform admin seeded for e***@domain"` (masked email). **Never log the password or
   the hash.** `AppProperties` `toString()` must mask `adminPassword`.
8. Audit `PLATFORM_ADMIN_SEEDED` (system actor, no details).

Changing the admin password: the admin uses the normal password-reset flow (email). Changing the
env variable later does nothing for an existing admin (documented, §12).

**No public path creates the role** (already true, now tested): `register-shop` always creates
`SHOP_OWNER`; the staff API rejects `PLATFORM_ADMIN` and `SHOP_OWNER`; invitation accept uses the
invitation's role. Tests in §10 prove it.

## 4. Suspended shops

`ShopStatus` already has `ACTIVE`, `SUSPENDED`.

| Point | Check | Result |
|-------|-------|--------|
| `POST /auth/login` | user's shop `status == SUSPENDED` (after the password check, so no shop-status oracle) | `403 SHOP_SUSPENDED` |
| `POST /auth/refresh` | same | `401 SHOP_SUSPENDED`, refresh cookie cleared |
| Every request (`JwtAuthenticationFilter`) | `AppUserDetails` gains `shopStatus` (loaded with the user, cached ≤ 30 s in a `shopStatus` cache, evicted on suspend/activate) | `401 SHOP_SUSPENDED` |
| Invitation accept, password reset | shop suspended | `403 SHOP_SUSPENDED` |
| Courier webhooks, scheduled jobs | still processed for suspended shops (orders in transit must finish) | no change |

Suspend also does `$inc tokenVersion` for all users of the shop, so even within the 30-second cache
window old tokens fail. Activate sets `ACTIVE`; users simply log in again.
`PLATFORM_ADMIN` itself has no shop and is never blocked by this.

## 5. Data model

No new collection except reads. Changes:

| Collection | Field | Notes |
|------------|-------|-------|
| `shops` | `status` (exists), `suspendedAt`, `suspendedBy`, `suspendReason` (≤ 300) | set by suspend, cleared by activate |
| `users` | — | `PLATFORM_ADMIN` row: `shopId: null` (already allowed by `SCHEMA.md`) |

Platform read indexes (documented cross-tenant exceptions, used only by `platform.repository`):
- `shops { status: 1, createdAt: -1 }` for the shop list filter.
- `shops { nameLower: 1 }` if search by name is slow (add `nameLower` only if needed; start with a
  case-insensitive regex on ≤ 1,000 shops).
- Statistics use existing `{shopId, ...}` indexes per shop or `estimatedDocumentCount`.

## 6. Endpoints

All `/api/v1/platform/**`, role `PLATFORM_ADMIN` only. Shop users → `403 FORBIDDEN`. No token → `401`.

| Method | Path | Body / query → response |
|--------|------|-------------------------|
| GET | `/platform/shops` | `?status&plan&q (name/email/phone)&page&size (≤ 100)` → page of `{id, name, ownerEmail, phone, status, plan, createdAt, ordersThisMonth}` |
| GET | `/platform/shops/{shopId}` | → `{shop profile, owner {name, email, lastLoginAt}, staffCount, plan, subscription, usage, productCount, orderCount, lastOrderAt, suspendedAt, suspendReason}`. Unknown id → `404` |
| POST | `/platform/shops/{shopId}/suspend` | `{reason}` (required) → shop detail. Already suspended → `200` no change. Audited `PLATFORM_SHOP_SUSPENDED` |
| POST | `/platform/shops/{shopId}/activate` | `{}` → shop detail. Audited `PLATFORM_SHOP_ACTIVATED` |
| PUT | `/platform/shops/{shopId}/plan` | `{plan, periodDays? (default config), note}` → subscription. Up or down. Audited `PLATFORM_PLAN_CHANGED` |
| GET | `/platform/plan-requests` | `?status (default PENDING_APPROVAL)&page&size` → page, oldest first |
| POST | `/platform/plan-requests/{id}/approve` | `{note?}` → request. Only `PENDING_APPROVAL`, else `409 PLAN_REQUEST_NOT_PENDING`. Applies `SUBSCRIPTION.md` §6.3. Audited |
| POST | `/platform/plan-requests/{id}/reject` | `{note}` → request; mock refund. Audited |
| GET | `/platform/stats` | → `{shops: {total, active, suspended}, plans: {FREE, STARTER, PRO}, ordersThisMonth, ordersToday, newShopsLast30Days, pendingPlanRequests, computedAt}`; cached 5 min |
| GET | `/platform/audit-logs` | `?shopId&scope&action&from&to&page&size` → page incl. `ip` (`AUDIT.md`) |

Here `shopId` in the **path** is allowed: the admin is choosing which shop to manage. This is the
only place in the API where a shop id comes from the request, and it is never used to set
`TenantContext` for a request. When a platform action must call tenant services (e.g. plan change),
use `SystemActorScope.runAs(shopId, platformActor, ...)` with a `SystemActor` built from the admin's
user id and name, so tenant code still reads the shop only from `TenantContext`.

Platform responses never include password hashes, tokens, `tokenVersion`, cost prices or customer
personal data beyond counts.

## 7. Rules

1. Only `com.sellerdesk.platform.*` may query without `shopId`. Code review: grep for repositories
   outside this package that lack `shopId`.
2. Every platform write: audited with `scope = PLATFORM`, `shopId` = the target shop.
3. Suspend requires a reason; activate does not.
4. A platform admin cannot suspend "their own shop" (they have none) and cannot be suspended.
5. Platform stats are read-only aggregates; no per-customer data leaves a shop.
6. Rate limiting: reuse `LoginAttemptLimiter` for admin login (same as shop users).

## 8. Failure handling

| Failure | Behaviour |
|---------|-----------|
| Env variables missing | no admin, warning, app runs normally |
| Email used by a shop user | error log, no admin created, app runs |
| Concurrent seed on two instances | unique email index; duplicate key ignored |
| Suspend while users are mid-request | requests already authenticated finish; next request `401 SHOP_SUSPENDED` |
| Plan change fails in subscription service | transaction rolled back, no audit entry, `5xx`/`409` returned |
| Stats query slow | `maxTimeMS 5000` → `503 PLATFORM_STATS_TIMEOUT` |

## 9. Configuration and env variables

```yaml
sellerdesk:
  platform:
    admin-email: ${PLATFORM_ADMIN_EMAIL:}
    admin-password: ${PLATFORM_ADMIN_PASSWORD:}   # secret, masked in toString, never logged
```

New env variables (names only): `PLATFORM_ADMIN_EMAIL`, `PLATFORM_ADMIN_PASSWORD` (secret). Both
optional; set both in local `.env` and on Render to get an admin. `ARCHITECTURE.md` already lists
`PLATFORM_ADMIN_EMAIL`; add the password variable there.

## 10. Test plan

Unit (`PlatformAdminSeederTest`):
- Both variables set, no user → admin created, password stored as bcrypt (`matches`), `shopId`
  `null`, no permissions.
- Run twice → still one admin, password hash unchanged.
- Missing email or password → no user, warning logged.
- Short password → no user.
- Email belongs to a `SHOP_OWNER` → user unchanged, error logged.
- Captured log output never contains the password or its hash.

Integration (`PlatformIntegrationTest extends MongoIntegrationTestBase`):
- **Every** `/api/v1/platform/**` endpoint with a token of `SHOP_OWNER`, `MODERATOR`, `PACKER`,
  `ACCOUNTANT` → `403`; without token → `401`. Use a parameterized test over a list of all platform
  routes; add a guard test that scans `RequestMappingHandlerMapping` for every `/api/v1/platform/**`
  route and fails if one is missing from the list.
- `PLATFORM_ADMIN` on shop endpoints (e.g. `/orders`) → `403` (unchanged).
- Suspend shop A → A's owner token on `/orders` → `401 SHOP_SUSPENDED`; login → `403 SHOP_SUSPENDED`;
  refresh → `401`; shop B unaffected. Activate → login works.
- Approve upgrade → shop plan changed, period set, audit entry with `scope PLATFORM`.
- No public path creates `PLATFORM_ADMIN`: `register-shop` with `role: PLATFORM_ADMIN` in the body →
  owner created as `SHOP_OWNER`; staff invite / role change to `PLATFORM_ADMIN` → `400`/`403`.
- Shop list / detail / stats contain data of all shops (the one place this is correct) and no
  secrets (assert JSON has no `passwordHash`, `tokenVersion`).

`TenantIsolationTest`: no nested class needed (platform is not tenant-owned), but add a test that a
shop user calling `/api/v1/platform/shops/{ownShopId}` → `403`, not their shop data.

## 11. Frontend

- Login works as today; `/auth/me` returns `shop: null` for the admin → the app routes to a
  separate `/platform` layout (no shop sidebar).
- Pages in `features/platform`: `PlatformShopsPage` (table + filters), `PlatformShopDetailPage`
  (suspend / activate with `ConfirmDialog` and reason, change plan `Modal`), `PlatformRequestsPage`
  (approve / reject), `PlatformStatsPage` (`StatCard`s), `PlatformAuditPage`.
- `lib/apiError.ts`: `SHOP_SUSPENDED` → clear the token, go to login with the message "This shop is
  suspended. Contact SellerDesk support."
- Only `components/ui` and tokens.

## 12. Assumptions

1. Exactly one platform admin; more can be added later by another seeding variable or a platform
   endpoint (not now).
2. The env password is only used at first creation; rotation happens through password reset.
3. Suspended shops' courier webhooks and jobs keep running so in-flight orders finish correctly.
4. Suspended at login returns `403` after a correct password (a wrong password still gets the
   generic `401`), so the status is not revealed to someone without the password.
5. Platform stats are cached 5 minutes in memory (one Render instance).
6. `PLATFORM_ADMIN` logs in on the same `/auth/login` endpoint; no separate admin login URL.

## 13. Files and classes to reuse

Backend (existing):
- `common/security/SecurityConfig` (add the `/api/v1/platform/**` rule before `/api/**`),
  `JwtAuthenticationFilter`, `AppUserDetails`, `AppUserDetailsService`, `RestSecurityErrorHandler`
  (new code `SHOP_SUSPENDED`), `Role.PLATFORM_ADMIN`, `SystemActor`, `SystemActorScope`, `CurrentUser`.
- `auth/service/AuthService` (login, refresh, reset checks), `LoginAttemptLimiter`, `UserService`.
- `auth/model/User`, `UserStatus`; `shop/model/Shop`, `ShopStatus`.
- `auth/service/PermissionMigrations` (startup runner style).
- `common/config/AppProperties` (add `Platform` record, masked), `CacheConfig` (`shopStatus`,
  `platformStats` caches).
- `common/util/Normalize`, `common/dto/PageResponse`, `common/error/*`.
- `subscription` services (`SUBSCRIPTION.md`), `@Audited` (`AUDIT.md`).
- Tests: `MongoIntegrationTestBase`.

Backend (new): `com.sellerdesk.platform.{controller.{PlatformShopController,
PlatformPlanRequestController, PlatformStatsController, PlatformAuditController},
service.{PlatformAdminSeeder, PlatformShopService, PlatformStatsService},
repository.{PlatformShopQueryRepository, PlatformStatsRepository}, dto.*}`.

Docs to update when built: `API.md` (platform section), `SECURITY.md` (fences, suspension),
`SCHEMA.md` (shop fields), `ARCHITECTURE.md` (env variables), `DEPLOYMENT.md` (Render variables).
