# Subscription module — Design (Phase 3)

Status: **design only** (2026-12-03). Not built yet. `SCOPE.md` lists "Subscription plans" as out
of scope; move it into scope when released.

Related: `PLATFORM.md` (admin approves upgrades, changes plans), `AUDIT.md` (plan changes audited),
`STAFF.md`, `PRODUCT.md`, `ORDER.md`, `NOTIFICATIONS.md` (scheduler pattern).

---

## 1. Purpose

Give every shop a plan (`FREE`, `STARTER`, `PRO`) with usage limits, let the owner request an
upgrade (paid through a **mock** payment for now), let a platform admin approve it, and move paid
plans back to `FREE` when they expire. Limits are enforced by one reusable component.

## 2. Decisions (and why)

| Decision | Why |
|----------|-----|
| Plans and limits **from configuration** (`sellerdesk.subscription.plans.*`), not from the database. | Changing a limit is a deploy, reviewed like code; no admin UI needed now. |
| One `subscriptions` document per shop (unique `shopId`). | Simple reads: one lookup per limit check. |
| Monthly usage in `subscription_usage` documents keyed by `{shopId, period}` where `period` = Dhaka month `YYYY-MM`. | "Monthly reset" without a reset job: a new month is a new document, starting at 0. |
| One component `PlanLimitGuard` with `check(LimitType)` / `consume(LimitType)`, called by services before creating. | One place for the rule and the error. Services stay one line. |
| Payment behind an interface `PaymentGateway`; only `MockPaymentGateway` exists now. | A real gateway (bKash, SSLCommerz) later replaces one bean. |
| Upgrades need **platform-admin approval** after payment. | Mock payment proves nothing; a human checks. Also fits manual bKash payments later. |
| **Downgrade never deletes or hides data.** Only new creation above the limit is blocked. | Losing a seller's data because a payment lapsed is unacceptable. |
| Existing shops get the default plan by an idempotent startup migration. | Every shop must have a subscription before limits are enforced. |

## 3. Plans and limits

`LimitType`:
- `ORDERS_PER_MONTH`: orders created in the Dhaka calendar month.
- `ACTIVE_PRODUCTS`: products not archived.
- `STAFF_USERS`: users of the shop except the owner, `ACTIVE` + pending invitations.

Defaults (`-1` = unlimited):

| Plan | Price / 30 days | `ORDERS_PER_MONTH` | `ACTIVE_PRODUCTS` | `STAFF_USERS` |
|------|-----------------|--------------------|-------------------|---------------|
| `FREE` | 0 | 100 | 30 | 1 |
| `STARTER` | 50000 poisha (৳500) | 1000 | 300 | 5 |
| `PRO` | 150000 poisha (৳1,500) | -1 | -1 | 20 |

```yaml
sellerdesk:
  subscription:
    default-plan: FREE                    # new shops and the migration of existing shops
    period-days: 30
    jobs-enabled: ${SUBSCRIPTION_JOBS_ENABLED:true}
    expiry-cron: "0 10 0 * * *"           # 00:10 Asia/Dhaka daily
    payment-provider: ${SUBSCRIPTION_PAYMENT_PROVIDER:MOCK}   # only MOCK exists
    mock-payment-mode: OK                 # OK | FAIL (tests)
    plans:
      FREE:    { price: 0,      limits: { ORDERS_PER_MONTH: 100,  ACTIVE_PRODUCTS: 30,  STAFF_USERS: 1 } }
      STARTER: { price: 50000,  limits: { ORDERS_PER_MONTH: 1000, ACTIVE_PRODUCTS: 300, STAFF_USERS: 5 } }
      PRO:     { price: 150000, limits: { ORDERS_PER_MONTH: -1,   ACTIVE_PRODUCTS: -1,  STAFF_USERS: 20 } }
```

Validated at startup: all three plans and all limit types present, limits `-1` or `≥ 0`,
prices `≥ 0`. `SUBSCRIPTION_PAYMENT_PROVIDER` other than `MOCK` → startup fails.

## 4. Data model

### 4.1 `subscriptions` (tenant-owned)

| Field | Type | Req | Notes |
|-------|------|-----|-------|
| `_id` | ObjectId | Y | |
| `shopId` | ObjectId | Y | unique |
| `plan` | String | Y | `FREE`, `STARTER`, `PRO` |
| `status` | String | Y | `ACTIVE`, `EXPIRED` (paid plan ran out and fell back to `FREE`; shown once to the owner) |
| `currentPeriodStart`, `currentPeriodEnd` | Date | N | `null` for `FREE` |
| `changedBy`, `changedByName`, `changedAt` | | Y | last plan change (user, platform admin or `SystemActor`) |
| `version`, `createdAt`, `updatedAt` | | Y | `@Version` |

Indexes: `{ shopId: 1 }` unique; `{ plan: 1, currentPeriodEnd: 1 }` partial (`currentPeriodEnd`
exists) for the **expiry job only** (documented cross-tenant system query, like the courier
reconciler; not tenant data access on behalf of a user).

### 4.2 `subscription_usage` (tenant-owned)

| Field | Type | Notes |
|-------|------|-------|
| `_id` | ObjectId | |
| `shopId` | ObjectId | |
| `period` | String | `YYYY-MM` in Asia/Dhaka |
| `ordersCreated` | Int32 | `$inc` only |
| `expiresAt` | Date | period end + 400 days (TTL) |

Indexes: `{ shopId: 1, period: 1 }` unique; `{ expiresAt: 1 }` TTL (single-field by MongoDB rule).

### 4.3 `plan_requests` (tenant-owned)

| Field | Type | Notes |
|-------|------|-------|
| `_id`, `shopId` | ObjectId | |
| `requestId` | String | client UUID, idempotency; unique with `shopId` |
| `fromPlan`, `toPlan` | String | `toPlan` > `fromPlan` (upgrade only; downgrades are platform-only) |
| `amount` | Int64 | poisha, from config at request time |
| `payment` | Object | `{provider: "MOCK", reference, status: PAID\|FAILED, paidAt}` |
| `status` | String | `PENDING_APPROVAL`, `APPROVED`, `REJECTED`, `PAYMENT_FAILED`, `CANCELLED` |
| `decidedBy`, `decidedByName`, `decidedAt`, `decisionNote` | | platform admin |
| `createdBy`, `createdByName`, `createdAt`, `version` | | |

Indexes: `{ shopId: 1, createdAt: -1 }`; `{ shopId: 1, requestId: 1 }` unique partial;
`{ status: 1, createdAt: 1 }` for the platform queue (platform-only, documented exception).
At most one `PENDING_APPROVAL` per shop (checked in the service; second → `409 PLAN_REQUEST_PENDING`).

## 5. `PlanLimitGuard` (the reusable component)

```java
@Component
public class PlanLimitGuard {
    /** Throws PlanLimitExceededException (402 PLAN_LIMIT_REACHED) if creating one more would exceed. */
    public void check(LimitType type);
    /** ORDERS_PER_MONTH only: atomic conditional $inc in the caller's transaction. */
    public void consumeOrder();
}
```

- Shop from `TenantContext.requireShopId()`; never a parameter.
- `check(ACTIVE_PRODUCTS)`: `count {shopId, archived: false}` (or the product module's active
  filter) `< limit`. `check(STAFF_USERS)`: active staff + pending invitations `< limit`.
- `consumeOrder()`: `findAndModify {shopId, period, ordersCreated: {$lt: limit}}` `$inc 1`, upsert
  for a new month (handle the duplicate-key race by retrying once). No match → limit reached.
  Runs **inside** `OrderService.create`'s `TransactionRunner` transaction, so a failed order create
  rolls the increment back. Unlimited (`-1`) still increments (for statistics).
- A missing `subscriptions` document → treated as `default-plan` and created (safety net).

Call sites (one line each, before the write):

| Service method | Call |
|----------------|------|
| `OrderService.create` | `planLimitGuard.consumeOrder()` |
| `ProductService.create`, `ProductService.unarchive` (if exists) | `planLimitGuard.check(ACTIVE_PRODUCTS)` |
| `StaffService.invite` (and re-enable a disabled user) | `planLimitGuard.check(STAFF_USERS)` |

Order **edits**, status changes and imports of existing data are never limited.

## 6. Rules

1. **Monthly reset**: automatic by `period` key (Dhaka month). No job.
2. **Downgrade** (expiry or platform change) with data above the new limit:
   - nothing is deleted, archived or hidden; existing products stay sellable, staff keep access;
   - creating new items of that type is blocked until usage is below the limit (`402`);
   - the owner sees a banner: "You have 45 products; FREE allows 30. Archive 15 or upgrade to add
     new products."
   - orders already counted this month stay counted; if `ordersCreated ≥` new limit, new orders are
     blocked until next month or an upgrade.
3. **Upgrade** takes effect only at platform approval: `plan = toPlan`, `currentPeriodStart = now`,
   `currentPeriodEnd = now + period-days`. Approving while already on that plan extends from the
   later of now and the current end (renewal).
4. **Expiry job** (`SubscriptionJobs`, `@Scheduled(cron = expiry-cron, zone = "Asia/Dhaka")`, off when
   `sellerdesk.scheduling.enabled` or `jobs-enabled` is false):
   - reads subscriptions with `plan != FREE` and `currentPeriodEnd ≤ now` (ids and shopIds only);
   - for **each** shop: `SystemActorScope.runAs(shopId, SystemActor.system(), () -> service.expire(id))`
     inside its own `try/catch` (one bad shop never stops the others);
   - `expire` re-reads by `{_id, shopId}` and checks the condition again (idempotent; a renewal
     between read and write wins), sets `plan = FREE`, `status = EXPIRED`, audits `PLAN_EXPIRED`;
   - the job asserts `TenantContext.getShopId() == null` before and after the loop; `runAs` restores
     the context in `finally`, so a shop id never leaks to the next shop or another job.
5. New shop registration creates `subscriptions {plan: default-plan}` in the same transaction as the
   shop.
6. **Existing shops**: `SubscriptionMigrations` (`ApplicationRunner`, like `PermissionMigrations`)
   inserts `default-plan` for every shop without a subscription. Idempotent: insert with the unique
   `shopId` index; duplicate key = already done. Runs at every startup, cheap.
7. Money in integer poisha.

## 7. Endpoints (shop side)

Base `/api/v1`. Shop from the JWT. Platform endpoints are in `PLATFORM.md`.

| Method | Path | Permission | Body → response |
|--------|------|------------|-----------------|
| GET | `/subscription` | any authenticated shop user | → `{plan, status, currentPeriodEnd, limits: {type: limit}, usage: {ORDERS_PER_MONTH, ACTIVE_PRODUCTS, STAFF_USERS}, pendingRequest?}` |
| GET | `/subscription/plans` | any shop user | → `[{plan, price, limits}]` |
| POST | `/subscription/upgrade-requests` | `SHOP_OWNER` | `{requestId, toPlan}` → `201 PlanRequestResponse`. Charges through `PaymentGateway`; `PAID` → `PENDING_APPROVAL`; `FAILED` → `PAYMENT_FAILED` (`402 PAYMENT_FAILED`). Same `requestId` → `200` existing. Audited `PLAN_UPGRADE_REQUESTED` |
| GET | `/subscription/upgrade-requests` | `SHOP_OWNER` | → page, newest first |
| POST | `/subscription/upgrade-requests/{id}/cancel` | `SHOP_OWNER` | only `PENDING_APPROVAL` → `CANCELLED` (mock refund) |

Errors: `402 PLAN_LIMIT_REACHED` `{details: {limitType, limit, used, plan}}` from any guarded create;
`409 PLAN_REQUEST_PENDING`; `400 VALIDATION_FAILED` (`toPlan` not higher); `404` (another shop's
request id).

## 8. Payment interface

```java
public interface PaymentGateway {
    PaymentResult charge(String shopId, Plan plan, long amountPoisha, String idempotencyKey);
    PaymentResult refund(String paymentReference);
}
record PaymentResult(PaymentStatus status, String reference, String failureReason) {}
```

`MockPaymentGateway`: `OK` → `PAID`, reference `MOCK-<uuid>`; `FAIL` → `FAILED`. Never logs card or
wallet data (there is none). Selected by `payment-provider`.

## 9. Failure handling

| Failure | Behaviour |
|---------|-----------|
| Limit reached | `402 PLAN_LIMIT_REACHED`, nothing written |
| Order create fails after `consumeOrder` | transaction rollback undoes the increment |
| Two orders race for the last slot | conditional `$inc`: exactly one wins |
| Products / staff race (count check) | may exceed by 1 under a race (accepted, §11) |
| Payment fails | request `PAYMENT_FAILED`, `402 PAYMENT_FAILED`, plan unchanged |
| Expiry job fails for one shop | logged with shopId, others continue, retried next day |
| Missing subscription doc | created with `default-plan` |
| Invalid config | startup fails |

## 10. Test plan

Unit:
- `PlanLimitGuard`: below / at / above each limit; `-1` unlimited; new month starts at 0 (clock
  fixed at 2026-11-30 23:59 Dhaka vs 2026-12-01 00:00 Dhaka).
- Downgrade: 45 products on FREE (30) → existing still readable/editable, create → `402`, archive 16 →
  create allowed.
- Expiry: `currentPeriodEnd` passed → FREE + EXPIRED + audit; renewed in between → unchanged; one
  shop throws → next shop still processed; `TenantContext` empty after the job.
- Upgrade request: mock OK → `PENDING_APPROVAL`; mock FAIL → `PAYMENT_FAILED`; second pending →
  `409`; idempotent `requestId`.
- Migration: run twice → one subscription per shop.

Integration (`SubscriptionIntegrationTest extends MongoIntegrationTestBase`):
- FREE shop creates 100 orders (use a small limit via test properties, e.g. 3) → next `402`; an order
  create that fails for stock reasons does not consume.
- Concurrency: limit 1, two parallel creates → one `201`, one `402`.
- Staff invite blocked at limit; product create blocked at limit.
- Owner-only endpoints: staff `403`, admin `403`.

`TenantIsolationTest` → `@Nested class Subscriptions`:
- Shop B's upgrade request id → `404` (get, cancel).
- Shop A's usage is not affected by B's orders.
- `shopId` in the upgrade body ignored.

## 11. Assumptions

1. HTTP `402` is used for limit and payment errors so the frontend can show "upgrade" instead of a
   permission message (`403`).
2. Small over-limit races for products and staff are acceptable; only orders (the billable metric)
   use an atomic counter.
3. Existing shops get `FREE` (the configured default) and keep all their data under rule 6.2; the
   platform admin can move a shop to a higher plan manually (`PLATFORM.md`).
4. Downgrades are done only by the platform admin or by expiry, never by the owner, in this phase.
5. No reminder notification before expiry in this phase (can reuse `NOTIFICATIONS.md` later).
6. Feature gating (e.g. PRO-only profit) is not part of this phase; only numeric limits.
7. Staff above the limit after a downgrade keep access (disabling people automatically would break
   the shop's daily work).

## 12. New environment variables (names only)

- `SUBSCRIPTION_JOBS_ENABLED` (optional, default `true`)
- `SUBSCRIPTION_PAYMENT_PROVIDER` (optional, default `MOCK`)

## 13. Files and classes to reuse

Backend (existing):
- `common/security/TenantContext`, `CurrentUser`, `SystemActor`, `SystemActorScope`, `TenantCriteria`.
- `common/transaction/TransactionRunner` (order create transaction).
- `common/config/AppProperties` (add `Subscription` record), `SchedulingConfig` and the
  `sellerdesk.scheduling.enabled` switch, `ClockConfig`.
- `notification/service/NotificationJobs` (copy its scheduling style and per-shop loop).
- `auth/service/PermissionMigrations` (copy its idempotent startup-migration style).
- `auth/service/AuthService` (shop registration: create the subscription there).
- `order/service/OrderService`, product service, `staff` service (guard call sites).
- `common/error/AppException` family + `GlobalExceptionHandler` (add `402` mapping).
- `@Audited` (`AUDIT.md`).
- Tests: `MongoIntegrationTestBase`, `TenantIsolationTest`.

Backend (new): `com.sellerdesk.subscription.{controller.SubscriptionController,
service.{PlanLimitGuard, SubscriptionService, SubscriptionJobs, SubscriptionMigrations,
PaymentGateway, MockPaymentGateway}, repository.*, dto.*, model.{Subscription, SubscriptionUsage,
PlanRequest, Plan, LimitType}}`.

Frontend: `api/subscription.ts`; `features/subscription/SubscriptionPage.tsx` (plan card, usage
meters, upgrade `Modal`, request history `Table`); a global handler in `lib/apiError.ts` for
`PLAN_LIMIT_REACHED` showing an `Alert` with an upgrade link; downgrade banner in the main layout.
Only `components/ui` and tokens (`docs/UI.md`).

Docs to update when built: `API.md`, `SCHEMA.md`, `SCOPE.md`, `ARCHITECTURE.md` (scheduler list).
