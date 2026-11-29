# Notifications and Scheduler module — Design (Phase 2)

Tells shop staff about things that need attention (stock running out, orders nobody confirmed,
returns checked, courier payouts that do not add up) inside the app, and optionally by email. Some
alerts come from **events** right after something happened; others come from **scheduled jobs**
that look for a condition (nothing happened for too long, a daily summary).

Status: **backend and frontend built** (2026-11-29). Frontend `features/notifications` (bell in the top
bar, `/notifications`, email switches on the Settings page). Backend package `com.sellerdesk.notification`,
plus `shop.repository.ShopRoutingRepository`, the events `returns.service.ReturnReceivedEvent` and
`cod.service.SettlementPaymentRecordedEvent`. Configuration `sellerdesk.scheduling.enabled` (all
`@Scheduled` jobs) and `sellerdesk.notifications.*` (`jobs-enabled`, `low-stock-interval`,
`stale-pending-interval`, `daily-summary-cron`), env vars in `backend/.env.example`; the test profile
turns scheduling off. Built as designed, with two details:
- `PUT /shop` treats the notification settings as optional: left out = unchanged (older clients
  never switch off someone's emails);
- the unread count uses the list index with a `readBy` filter (no separate index).
Backend package `com.sellerdesk.notification`, frontend `features/notifications` (bell in the top bar).

Related: `ARCHITECTURE.md` §1 (module rules), §3 (`TenantContext`); `COURIER.md` §5
(`SystemActorScope`), §6 (jobs); `RETURNS.md` §4 (after-commit listener + sweep); `COD.md` §4;
`INVENTORY.md` §1 (low-stock threshold); `DEPLOYMENT.md` (one Render instance, UptimeRobot);
`SECURITY.md` §3–5; `SCHEMA.md` §10–11.

---

## 1. Decisions (and why)

Decided 2026-11-29 (§10).

| Decision | Why |
|----------|-----|
| **In-app notifications are documents in `notifications`, one per alert per shop**, not per user. Who sees one follows a **permission per type** (§2); read state is kept **per user** (`readBy`). | A shop has a handful of staff. One document per alert keeps writes small and dedupe simple; `readBy` lets the packer mark "low stock" read without hiding it from the owner. |
| **Every notification has a `dedupeKey`, unique per shop.** Creating one is an insert; a duplicate key means "already told", and nothing happens. | Jobs run again and again, events can be delivered twice (after-commit + sweep, retries). The unique index makes every trigger idempotent without any "did I already send this?" read first. |
| **Notifications expire after 90 days** (`expiresAt` + TTL index). | Old alerts have no value and the collection would grow forever. MongoDB deletes them itself. |
| **Events for things that just happened** (return received, settlement payment with a difference): an `@TransactionalEventListener(AFTER_COMMIT)` creates the notification in its own new transaction. | The alert must not exist if the business change rolled back, and a notification problem must never fail or roll back the business change (same pattern as `RETURNS.md` §4). |
| **Scheduled jobs for conditions** (stock is low, an order waited too long, a daily summary): `@Scheduled`, one shop after the other. | "Nothing happened for 24 hours" has no event. Low stock is checked by a job rather than on every stock movement, so busy confirm / ship paths never pay for it. |
| **Jobs find shops through one cross-shop routing read (ids only), then run each shop inside `SystemActorScope`.** | Same rule as the courier jobs (`COURIER.md` §5): normal tenant code reads the shop only from `TenantContext`; the job sets it from a trusted source (our own `shops` collection) and clears it in `finally`. |
| **One shop failing never stops the others**: try/catch per shop, log, continue. | A broken document in one shop must not cost every other seller their alerts. |
| **Single Render instance assumed; correctness does not depend on it.** Dedupe keys make a doubled run harmless; a simple lease lock is designed (not built) for when we scale (§5). | `DEPLOYMENT.md`: one web service. Building distributed locking now is effort for a problem we do not have. |
| **Email only for a few types, opt-in per shop, sent after commit on another thread**; a mail failure is logged and recorded on the notification, never thrown. | Email is slow and can fail; the in-app notification is the source of truth. Sellers decide how much mail they want. |
| **No WebSocket.** The frontend polls `GET /notifications/unread-count` every 60 s while the tab is visible. | WebSocket is out of scope (`SCOPE.md`). One tiny indexed count per minute per open tab is cheap. |

---

## 2. Data: `notifications` (tenant-owned, owner `notification`)

| Field | Type | Req | Notes |
|-------|------|-----|-------|
| `_id` | ObjectId | Y | |
| `shopId` | ObjectId | Y | from `TenantContext` (request or `SystemActorScope`), never from a body |
| `type` | String | Y | `LOW_STOCK`, `STALE_PENDING_ORDER`, `RETURN_RECEIVED`, `SETTLEMENT_DIFFERENCE`, `DAILY_SUMMARY` |
| `severity` | String | Y | `INFO`, `WARNING` (for the icon / colour) |
| `title` | String | Y | ≤ 120, e.g. `"Low stock: TEE-M"` |
| `message` | String | Y | ≤ 500, plain text, e.g. `"Only 2 left (threshold 5)."` |
| `link` | Object | N | `{kind, id}`: `kind` ∈ `ORDER`, `RETURN`, `SETTLEMENT`, `VARIANT`, `INVENTORY`, `DASHBOARD`. The frontend builds the URL; the backend never stores a URL |
| `requiredPermission` | String | Y | who may see it, from the type (table below) |
| `dedupeKey` | String | Y | ≤ 200, unique per shop (below) |
| `readBy` | Array\<ObjectId\> | Y | users who marked it read |
| `email` | Object | N | `{status: SENT \| FAILED \| SKIPPED, at, error?}` for types that email |
| `createdAt` | Date | Y | |
| `expiresAt` | Date | Y | `createdAt + 90 days`; TTL |

### Types

| Type | Severity | Seen with | Link | `dedupeKey` | Text (example) |
|------|----------|-----------|------|-------------|----------------|
| `LOW_STOCK` | WARNING | `STOCK_VIEW` | `VARIANT` | `LOW_STOCK:{variantId}:{episode}` | "Low stock: TEE-M" / "Only 2 left (threshold 5). 1 more is reserved." |
| `STALE_PENDING_ORDER` | WARNING | `ORDER_VIEW` | `ORDER` | `STALE_PENDING:{orderId}` | "SD-1042 waiting 26 h" / "Rahim's order is still PENDING. Confirm or cancel it." |
| `RETURN_RECEIVED` | INFO | `RETURN_VIEW` | `RETURN` | `RETURN_RECEIVED:{returnId}` | "Return of SD-1042 received" / "2 back on the shelf, 1 damaged." |
| `SETTLEMENT_DIFFERENCE` | WARNING | `COD_VIEW` | `SETTLEMENT` | `SETTLEMENT_DIFF:{settlementId}:{paymentCount}` | "STL-12: courier paid ৳500 less" / "STL-12: courier paid ৳200 more" |
| `DAILY_SUMMARY` | INFO | `REPORT_VIEW` | `DASHBOARD` | `DAILY:{yyyy-MM-dd}` (Dhaka day) | "Yesterday: 18 orders, 12 delivered, 2 returned. COD outstanding ৳24,300." |

Money in texts is formatted on the server with the same rules as the app (`৳1,23,456.78`, integer
poisha in, no floating point). Texts are short English; the frontend shows them as they are.

`LOW_STOCK` episodes: a variant gets **one** alert per time it drops to low/out; after a restock
the episode ends, and the next drop is a new episode. Implemented without extra state by putting
the last stock-in into the key: `LOW_STOCK:{variantId}:{lastStockInMovementId}` (the newest
`INITIAL` / `RESTOCK` / `RETURN` / positive `ADJUSTMENT` movement of the variant, `none` if there is
none). A restock that still leaves the variant low therefore gives one new alert (the stock changed,
and it is still low) — intended.

### Indexes (all tenant ones start with `shopId`)

1. `{shopId: 1, dedupeKey: 1}` **unique**: idempotent create.
2. `{shopId: 1, requiredPermission: 1, createdAt: -1, _id: -1}`: the list (newest first) for the
   permissions the user has (`$in`).
   The unread count uses the same index with a `readBy: {$ne: userId}` filter: one shop's
   notifications are a small set (90-day TTL), checked with `explain` in a test.
3. `{expiresAt: 1}` **TTL** (`expireAfterSeconds: 0`): MongoDB deletes expired documents in the
   background (about once a minute). A TTL index cannot be compound, so it does not start with
   `shopId`: documented exception, it is only used by the database itself, never by a query.

**Cleanup**: TTL only, no job. Dedupe keys expire with their notification, so a condition still true
after 90 days could alert again — acceptable.

---

## 3. Triggers

### Event-driven (after commit)

| Event | Published by | Inside | Notification |
|-------|--------------|--------|--------------|
| `ReturnReceivedEvent(shopId, returnId, orderNumber, restockable, damaged, missing)` | `ReturnService.receive` (also the one-step `/return`) | the receive transaction | `RETURN_RECEIVED` |
| `SettlementPaymentRecordedEvent(shopId, settlementId, number, difference, paymentCount, status)` | `SettlementService.recordPayment` | after the conditional update (no transaction: the listener uses `fallbackExecution = true`) | `SETTLEMENT_DIFFERENCE` for every recorded payment that leaves `difference ≠ 0` (short or over) |

Listener: `NotificationEventListener`, `@TransactionalEventListener(AFTER_COMMIT)` →
`SystemActorScope.runAs(event.shopId, SystemActor.system(), () -> notificationService.create(...))`,
in a new transaction (`TransactionRunner.runNew`), everything inside try/catch → log. The event
carries the `shopId` from our own record (the return, the settlement), never from a request body.
Lost events (crash between commit and listener) are not swept: these are "nice to know" alerts,
and the return / settlement itself shows the same facts.

### Scheduled jobs

All in `NotificationJobs`, zone `Asia/Dhaka`, off with `sellerdesk.notifications.jobs-enabled=false`
(tests call the job methods directly).

| Job | Schedule | Checks, per shop | Creates |
|-----|----------|------------------|---------|
| `lowStockSweep` | every 30 min (`fixedDelay PT30M`) | active variants of active products with `stockStatus` `LOW` or `OUT` (the existing low-stock list query, `INVENTORY.md` §5), max 200 per shop per run | one `LOW_STOCK` per variant per episode |
| `stalePendingSweep` | every hour (`fixedDelay PT1H`) | orders `PENDING` with `createdAt` older than `settings.stalePendingHours` (default 24) and newer than 7 days, max 100 per shop | one `STALE_PENDING_ORDER` per order (once) |
| `dailySummary` | `cron 0 0 8 * * *` (08:00 Dhaka) | yesterday's (Dhaka day) orders created / delivered / returned / cancelled, COD outstanding (`/cod/summary` sums), low-stock count | one `DAILY_SUMMARY` per day; email if opted in |

Notes:
- `fixedDelay` (not `fixedRate`): a slow run never overlaps the next one on the same instance.
- The scheduler pool gets 2 threads (`spring.task.scheduling.pool.size: 2`), so a slow daily
  summary does not delay the courier reconciler (Spring's default pool has 1 thread for **all**
  `@Scheduled` methods).
- Render free instances sleep when idle and run no jobs while asleep; UptimeRobot keeps it awake
  (`DEPLOYMENT.md`). A missed 08:00 summary is **not** caught up later.

---

## 4. Multi-tenant scheduling

A job has no HTTP request and no JWT, so `TenantContext` and the `SecurityContext` are **empty**
when it starts. Normal tenant code (`InventoryService`, `OrderService`, `NotificationService`) reads
the shop only from `CurrentUser` and would fail with `403`. The job handles it in two steps:

1. **Find the shops (cross-shop, ids only).** `ShopRoutingRepository.activeShopIds(afterId, limit)`
   (new, in `shop`, the only cross-shop read): `{status: ACTIVE}`, sorted by `_id`, paged by
   `_id > afterId` (no skip), returns only ids. Documented exception like
   `ShipmentRoutingRepository` (`SECURITY.md` §4), with an ArchUnit-style test that nothing else in
   `notification` reads across shops.
2. **Run each shop alone.** For every id:

```java
for (String shopId : shopIds) {
    try {
        SystemActorScope.runAs(shopId, SystemActor.system(), () -> work.accept(shopId));
    } catch (RuntimeException e) {
        failures++;
        log.warn("{} failed for shop {}: {}", jobName, shopId, e.toString());   // never the data
    }
}
log.info("{}: {} shops, {} failed, {} notifications", jobName, shops, failures, created);
```

- `SystemActorScope.runAs` sets `TenantContext = shopId` and a `SecurityContext` with the system
  actor (no permissions), runs the work, and **restores both in `finally`** — also when the work
  throws. A pooled scheduler thread therefore never carries a shop id into the next shop or the
  next job. (`SystemActorScopeTest` already proves the cleanup; a new test runs two shops in a row
  and checks the second sees only its own data.)
- The `shopId` comes only from our own `shops` collection, never from a notification, a request
  or an event payload written by a client.
- Inside the scope everything is ordinary tenant code: every query starts with `shopId`, exactly
  as in a request.
- **One shop failing** (bad data, a timeout) is caught per shop; the loop continues. A job-level
  failure (the routing query itself) is logged and the next run tries again.
- Each shop's work is bounded (max N items per shop per run) so one huge shop cannot make a run
  take hours.

---

## 5. One instance, and what changes if we scale

**Today:** one Render instance runs every job. `fixedDelay` prevents overlap on that instance.

**Duplicate runs are already harmless for correctness**: every notification insert is protected
by the unique `{shopId, dedupeKey}` index, so two instances running `dailySummary` at 08:00 create
one summary per shop; the second insert gets `DuplicateKeyException`, which is treated as "already
done" (and it does not send a second email, because email is sent only after a successful insert).

**What doubling would still cost**: double reads, double courier calls in the courier jobs. So when
we scale out, add a **lease lock** (designed now, built then):

```
job_locks { _id: "<jobName>", owner: "<instance id>", lockedUntil: Date }

claim:   findAndModify({_id: job, lockedUntil: {$lt: now}},
                       {$set: {owner: me, lockedUntil: now + lease}}, upsert: true)
         → got it: run;  DuplicateKey / no match: another instance holds it, skip this run
release: updateOne({_id: job, owner: me}, {$set: {lockedUntil: now}})
```

One atomic `findAndModify` per run, a lease (e.g. 10 min) longer than the job takes, so a crashed
instance's lock expires by itself. Equivalent to the ShedLock library's Mongo provider, which we
could use instead.

---

## 6. Email

Uses the existing `common.mail.EmailSender` (Spring Mail, `MAIL_USERNAME` / `MAIL_PASSWORD`, the
`from` in `AppProperties`). No new mail settings.

| Type | Email? | To |
|------|--------|----|
| `DAILY_SUMMARY` | yes, if opted in | the shop owner's login email |
| `SETTLEMENT_DIFFERENCE` | yes, if opted in | owner |
| `LOW_STOCK` | no by default; opt-in sends **one digest per sweep** (all new low-stock alerts of that run), not one mail per variant | owner |
| `STALE_PENDING_ORDER`, `RETURN_RECEIVED` | no (in-app only) | — |

**Per-shop opt-in**: new `settings.emailNotifications {dailySummary: false, settlementDifference:
false, lowStockDigest: false}` in `shops`, edited on the Settings page (`SHOP_SETTINGS`). All off
by default.

**Flow and failures**:
1. The notification is inserted (dedupe). Duplicate → nothing, no mail.
2. If the type emails and the shop opted in: `NotificationEmailSender.send(...)` is called
   `@Async` with everything it needs as parameters (shop name, owner email, text) — no
   `TenantContext` on that thread.
3. It catches every exception: logs (without the recipient's address in full), then records
   `email: {status: FAILED, at, error: "<exception class>"}` on the notification with a targeted
   `$set` by `{_id, shopId}`. Success → `SENT`. Not opted in → `SKIPPED` (or no field).
4. **No retries** in Phase 2: the in-app notification is there either way.

A mail outage therefore never fails a job, a request, or another shop's run.

---

## 7. Endpoints

Base `/api/v1`. Any logged-in shop user (no extra permission); the list only contains types whose
`requiredPermission` the user has. Shop from the JWT; another shop's id → `404`.

| Method | Path | Request → Response |
|--------|------|--------------------|
| GET | `/notifications` | `?unread=true\|false&page=&size=` (size ≤ 50) → page of `NotificationResponse {id, type, severity, title, message, link{kind, id}, read, createdAt}`, newest first |
| GET | `/notifications/unread-count` | → `{count}` (capped at 99 for the badge) |
| POST | `/notifications/{id}/read` | → `NotificationResponse` (`read: true`). Idempotent. Unknown, other shop's, or a type the user may not see → `404` |
| POST | `/notifications/read-all` | → `{updated}`. Marks every visible notification read for this user (`$addToSet readBy`) |

`read` = `readBy` contains the current user. Marking read never hides it from other users.

Settings: `PUT /shop` gets `settings.emailNotifications` and `settings.stalePendingHours` (`1`–`168`).

---

## 8. Backend structure

```
com.sellerdesk.notification
├── controller  NotificationController
├── service     NotificationService (create with dedupe, list, count, read, readAll),
│               NotificationEventListener, NotificationJobs (lowStockSweep, stalePendingSweep,
│               dailySummary, runPerShop helper), NotificationTexts (titles / messages, money format),
│               NotificationEmailSender (@Async, failures recorded), NotificationMapper
├── repository  NotificationRepository, NotificationQueryRepository
├── dto         NotificationResponse, UnreadCount
└── model       Notification, NotificationType, Severity, NotificationLink, EmailStatus
```

Dependencies: `notification → inventory` (low-stock rows), `order` (stale PENDING orders, daily
counts: new read methods), `returns` / `cod` (their events), `courier`/`cod` (outstanding sum),
`shop` (settings, routing), `auth` (owner email), `common`. Nothing points back: `returns` and
`cod` only publish events (records in their own packages).

Changes in existing code: `ReturnService` / `SettlementService` publish events; `OrderService`
read methods (`pendingOlderThan`, `dailyCounts`); `ShopSettings` fields; `ShopRoutingRepository`;
`spring.task.scheduling.pool.size: 2`; docs (`SCHEMA.md`, `API.md`, `ARCHITECTURE.md` jobs table,
`SCOPE.md`, `CLAUDE.md` tenant module list).

---

## 9. Tests

**Unit** (`NotificationServiceTest`, `NotificationTextsTest`, `NotificationJobsTest` with mocks):
- dedupe: create twice with the same key → one insert, the second `DuplicateKeyException` is
  swallowed and reported as "already exists"; no email for the duplicate;
- texts: money formatting from poisha (`50000 → ৳500`, `-50000 → −৳500`), plurals, truncation;
- `LOW_STOCK` episode keys: same episode → same key; after a restock → new key;
- `SETTLEMENT_DIFFERENCE` only when the difference after the payment is not 0 (short and over);
- per-shop loop: shop 2 throws → shops 1 and 3 still processed, failure counted;
  `TenantContext` is empty after the loop and between shops (checked inside the mocked work).

**Jobs, against a real MongoDB** (`NotificationJobsIntegrationTest extends MongoIntegrationTestBase`),
**calling the job methods directly** (`jobs.lowStockSweep()`, `jobs.stalePendingSweep()`,
`jobs.dailySummary(LocalDate)` with a fixed clock), scheduling off:
- low stock: a variant at threshold → one notification; run again → still one; restock above and
  drop again → a second one; an inactive variant / archived product → none;
- stale pending: an order 25 h old → one; 23 h → none; confirmed later → no new one; run twice → one;
- daily summary: counts for yesterday's Dhaka day (orders created 23:30 and 00:30 Dhaka land on
  the right days); run twice → one;
- one broken shop (a document that makes its query fail) → other shops still get notifications.

**Events**: receiving a return → one `RETURN_RECEIVED`; receiving twice → still one; a payment
leaving a −৳500 difference → one `SETTLEMENT_DIFFERENCE`; a listener failure (forced) → the receive
/ payment still succeeds.

**Email** (with the mocked `JavaMailSender` from `MongoIntegrationTestBase`):
- opted in → one mail to the owner, `email.status = SENT`; not opted in → no mail;
- `mailSender.send` throws → the job finishes, the notification exists with `email.status =
  FAILED`, other shops still processed, no exception reaches the caller;
- duplicate run → no second mail.

**Endpoints** (`NotificationControllerTest`): list newest first, `unread=true` filter, paging;
`unread-count`; mark read is per user (owner reads, packer still unread); `read-all`; a type the
user may not see (packer and `SETTLEMENT_DIFFERENCE`) is not listed and its id → `404`; no token →
`401`; `PLATFORM_ADMIN` → `403`.

**`TenantIsolationTest` → `@Nested class Notifications`** (`assertHiddenFromOtherShop`):
- A with B's notification id → `404` on `POST .../read`; B's `readBy` unchanged;
- A's list and unread count never include B's notifications (also after B's jobs ran);
- `read-all` as A changes only A's notifications;
- a job run for both shops writes each shop's notifications with its own `shopId`, and the
  event listener uses the event's shop (from our record), never anything else.

A module is done only when these pass (CLAUDE.md).

---

## 10. Resolved questions

Decided on 2026-11-29 (all recommended defaults):

1. **Read state**: per user (`readBy`); one document per alert per shop (§1, §2).
2. **Low-stock repeats**: one alert per low episode (§2).
3. **Low-stock trigger**: scheduled sweep every 30 min, not on every stock change (§3).
4. **Email opt-in**: all off by default; daily summary, settlement difference and a low-stock
   digest can be switched on per shop (§6).
5. **Email recipients**: the shop owner's login email only (§6).
6. **Retention**: 90 days, TTL index (§2).
7. **Scaling**: dedupe keys only now; the lease lock is built when a second instance is added (§5).
8. **Daily summary**: `REPORT_VIEW` (owner, accountant), 08:00 Asia/Dhaka about yesterday (§3).
9. **Settlement difference**: every payment that leaves a non-zero difference (§3).
10. **Lost events**: accepted; no sweep for event-driven alerts (§3).
11. **Missed schedules**: skipped, no catch-up on start-up; no email retries (§3, §6).
12. **Stale pending threshold**: per-shop `settings.stalePendingHours`, `1`–`168`, default 24 (§3, §7).
13. **Frontend**: separate task after the backend is built and tested.

No open questions remain.
