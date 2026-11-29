# Analytics module — Design (Phase 2)

Numbers a seller looks at once a day or once a week: how much they sold, how much actually came
in, what sells, where orders come from, how many come back, how reliable the courier is, and what
is still owed. Read-only: analytics never writes business data.

Status: **built** (backend 2026-11-29, frontend 2026-11-30: `frontend/src/features/analytics`, page `/analytics`). Backend package `com.sellerdesk.analytics`,
plus `order.service.OrderFinalDatesMigration`. Built as designed; the test seed (§8) uses October
2026 instead of November, so every date in it is in the past (the API refuses future dates).
Backend package `com.sellerdesk.analytics`, frontend `features/analytics` (`/analytics`).

Related: `ORDER.md` §2 (orders, `statusHistory`), `RETURNS.md` §2, `COURIER.md` §3 + `COD.md` §2
(shipments, payouts), `INVENTORY.md` §5 (low-stock list), `NOTIFICATIONS.md` §3 (daily summary
uses some of the same counts), `SECURITY.md` §3, `SCHEMA.md` §10 (indexes start with `shopId`).

---

## 1. Decisions (and why)

Decided 2026-11-29 (§10).

| Decision | Why |
|----------|-----|
| **Computed on request with MongoDB aggregation pipelines**, no pre-aggregated tables. | One shop has thousands, not millions, of orders a year. A pipeline over an indexed date range answers in well under a second, is always correct, and needs no second copy of the data to keep in sync. Pre-aggregation can be added later for one metric if it gets slow (§9). |
| **Every pipeline starts with `$match {shopId, <date range>}` on an index that starts with `shopId`.** | Tenant isolation (`SECURITY.md` §4) and speed: the database only ever reads one shop's documents in the asked range. |
| **Day, week and month boundaries are Asia/Dhaka**, done by MongoDB's `$dateTrunc` with `timezone: "Asia/Dhaka"` (§3). | Sellers think in Dhaka days. An order at 01:00 Dhaka on the 5th is stored as 19:00 UTC on the 4th; grouping in UTC would put it on the wrong day. |
| **Money stays `long` poisha. Rates are returned as counts plus an integer `rateBasisPoints`** (10000 = 100 %), rounded half up in integers. | No floating point anywhere (`SCHEMA.md` §2). The frontend formats `9250` as "92.5 %". |
| **"Sales" = Σ `total` of orders created in the range, not cancelled. "Delivered revenue" = Σ `total` of orders delivered in the range (by delivery date).** | Sales is what was booked (a demand signal), delivered revenue is what really happened. Many F-commerce orders never arrive (refused, unreachable), so the gap between the two is the number sellers care most about. |
| **New fields `deliveredAt`, `returnedAt`, `cancelledAt` on orders** (set by the transition, backfilled once from `statusHistory`), with an index `{shopId, deliveredAt}`. | "Delivered in the range" otherwise needs `$elemMatch` on `statusHistory`, which no index covers: a full scan of the shop's orders. One top-level date per final status makes it an index range. |
| **Shipments get an index `{shopId, finishedAt}`** (the COD one is partial on `OPEN` only). | Courier success rate counts every finished shipment in a range, settled or not. |
| **Results are cached per shop for a short time** (Caffeine, 2 min). No eviction on writes. | Analytics pages are opened, re-opened and switched between granularities; the same pipeline should not run five times a minute. Being up to 2 minutes behind is fine for analytics; evicting on every order write would cost more than it saves. |
| **New permission `ANALYTICS_VIEW`**, owner and accountant by default. | The whole page is about money. Separate from `REPORT_VIEW` (dashboard money tiles) so an owner can give one without the other. |
| **Range limits**: at most 366 days; `day` buckets at most 92 days, `week` at most 366 days, `month` at most 366 days. | Keeps every pipeline bounded and every chart readable (≤ 92 points). A seller comparing years uses `month`. |
| **Empty buckets are filled with zeros by the server.** | A chart with gaps on quiet days lies about the trend; filling in Java is cheap (≤ 92 buckets). |

---

## 2. Metrics

`R = [from, to]`: Dhaka days, inclusive; turned into the UTC instants `[start of from, start of to + 1)`
(§3). Every `$match` below starts with `{shopId: <S>}`. "Index" names refer to `SCHEMA.md`.

### 2.1 Sales and order count by day / week / month

**Collection** `orders`. **Index** `{shopId, createdAt, _id}` (exists: `shopId_createdAt_id`).

```
$match  {shopId: S, createdAt: {$gte: R.start, $lt: R.end}}
$group  {_id: {$dateTrunc: {date: "$createdAt", unit: <day|week|month>, timezone: "Asia/Dhaka",
                            startOfWeek: "saturday"}},
         orders:          {$sum: 1},
         cancelled:       {$sum: {$cond: [{$eq: ["$status", "CANCELLED"]}, 1, 0]}},
         sales:           {$sum: {$cond: [{$ne: ["$status", "CANCELLED"]}, "$total", 0]}}}
$sort   {_id: 1}
```

Delivered side (separate pipeline, merged by bucket in Java):

```
$match  {shopId: S, deliveredAt: {$gte: R.start, $lt: R.end}}          // index {shopId, deliveredAt}
$group  {_id: {$dateTrunc: {date: "$deliveredAt", ...same...}},
         deliveredOrders: {$sum: 1}, deliveredRevenue: {$sum: "$total"}}
```

Response: `{granularity, buckets: [{start (YYYY-MM-DD, Dhaka), orders, cancelled, sales,
deliveredOrders, deliveredRevenue}], totals: {...same fields..., averageOrderValue}}`
(`averageOrderValue = sales / (orders − cancelled)`, integer division, rounded half up).

**Cost**: reads only the orders in the range through the index (an index range scan, then a fetch
per order). A busy shop with 300 orders/day → ~110k documents for a full year: a few hundred ms on
Atlas. Fields used are small; the `$group` keeps ≤ 366 groups in memory.

### 2.2 Revenue vs delivered revenue

Part of 2.1 (`sales` vs `deliveredRevenue` per bucket and in total), plus:

- `deliveryRate = deliveredOrders / (deliveredOrders + returnedOrders)` on orders **finished** in
  the range (`deliveredAt` / `returnedAt` in R): third small pipeline on index
  `{shopId, returnedAt}`, a count only.
- `codCollected` = Σ `collectedAmount` of shipments delivered in R (index `{shopId, finishedAt}`),
  shown next to delivered revenue (delivered revenue includes advance payments; collected COD does not).

### 2.3 Top products and variants

**Collection** `orders`. **Index** `shopId_createdAt_id`.

```
$match   {shopId: S, createdAt: R, status: {$ne: "CANCELLED"}}
$unwind  "$items"
$group   {_id: "$items.productId" | "$items.variantId",
          name: {$first: "$items.productName"}, variantName: {$first: ...}, sku: {$first: ...},
          quantity: {$sum: "$items.quantity"}, revenue: {$sum: "$items.lineTotal"},
          orders: {$sum: 1}}
$sort    {revenue: -1, _id: 1} | {quantity: -1, _id: 1}
$limit   N (1–50, default 10)
```

`revenue` is the item's `lineTotal` (before the order-level discount, which is not split across
items). Names come from the order snapshots, so a renamed product shows the name it was
sold under; the latest name is looked up from `products` for the top N only (one `$in` query).

**Cost**: like 2.1 plus `$unwind` (≈ 2–3 items per order → ~300k rows for a busy shop's year) and
one group per product/variant. Hundreds of ms; the heaviest metric. `allowDiskUse: false`,
`maxTimeMS: 5000` (§9).

### 2.4 Order status funnel

**Collection** `orders`. **Index** `shopId_createdAt_id`.

Orders **created** in R, and how far each one got (from `statusHistory`, so an order that was
confirmed and later cancelled still counts as "confirmed"):

```
$match   {shopId: S, createdAt: R}
$project {reached: "$statusHistory.to"}                    // array of statuses ever entered
$group   {_id: null,
          created:   {$sum: 1},
          confirmed: {$sum: {$cond: [{$in: ["CONFIRMED", "$reached"]}, 1, 0]}},
          packed, shipped, delivered, returned, cancelled: ...same pattern...}
```

Response: `{steps: [{status, count, rateBasisPoints (vs created)}], cancelledBeforeShipping,
stillOpen (now PENDING..SHIPPED)}`.

**Cost**: same scan as 2.1, one group. `statusHistory` has ≤ 8 entries.

### 2.5 Source breakdown

**Collection** `orders`. **Index** `shopId_createdAt_id` (one pass over the range; the
`shopId_source_createdAt_id` index would need one range per source, no gain).

```
$match {shopId: S, createdAt: R}
$group {_id: "$source", orders: {$sum: 1},
        sales: {$sum: {$cond: [{$ne: ["$status","CANCELLED"]}, "$total", 0]}},
        delivered: {$sum: {$cond: [{$eq: ["$status","DELIVERED"]}, 1, 0]}}}
```

Response: one row per source (all five, zeros included) with `orders`, `sales`, `delivered`, and
`deliveryRateBasisPoints` (delivered / not cancelled) — which channel brings orders that arrive.

### 2.6 Return rate and reasons

**Collection** `returns`. **Index** `shopId_createdAt_id` (exists).

```
$match {shopId: S, createdAt: R, status: {$ne: ...}}       // every status, a return is a return
$group {_id: {kind: "$kind", reason: "$reason"}, returns: {$sum: 1},
        units: {$sum: {$sum: "$items.expectedQuantity"}},
        damaged: {$sum: {$sum: "$items.damagedQuantity"}},
        loss: {$sum: {$ifNull: ["$returnShippingLoss", 0]}}}
```

Rates (denominators from `orders`, counts on `returnedAt` / `deliveredAt` in R):

- **RTO rate** = orders that became `RETURNED` in R / (orders `DELIVERED` + `RETURNED` in R):
  parcels that never reached the customer.
- **After-delivery return rate** = `AFTER_DELIVERY` returns created in R / orders `DELIVERED` in R.
 

Response: `{rtoRate{returned, finished, rateBasisPoints}, afterDeliveryRate{...},
byReason: [{reason, kind, returns, units, damaged, loss}], totalLoss}`.

**Cost**: small (returns are a few % of orders), index range scan.

### 2.7 Courier delivery success rate

**Collection** `shipments`. **Index** new `{shopId, finishedAt}`.

```
$match {shopId: S, finishedAt: R, status: {$in: ["DELIVERED", "RETURNED"]}}
$group {_id: "$provider",
        delivered: {$sum: {$cond: [{$eq: ["$status","DELIVERED"]}, 1, 0]}},
        returned:  {$sum: {$cond: [{$eq: ["$status","RETURNED"]}, 1, 0]}},
        codMismatches: {$sum: {$cond: ["$codMismatch", 1, 0]}},
        collected: {$sum: {$ifNull: ["$collectedAmount", 0]}},
        avgDeliveryMillis: {$avg: {$subtract: ["$finishedAt", "$createdAt"]}}}   // delivered only, see below
```

`successRateBasisPoints = delivered / (delivered + returned)`. `averageDeliveryHours`: booking
(`createdAt`) → `DELIVERED` (`finishedAt`), delivered shipments only (the `$avg` uses a `$cond` that
gives `null` for returned ones, which `$avg` skips); `$avg` returns a double, which Java rounds to
whole hours — the only non-integer value in the module, and not money.

**Cost**: small; one shipment per courier order, index range.

### 2.8 Outstanding COD

Reuses `SettlementService.summary()` (`COD.md` §5): per courier, unsettled payouts + what open
settlements still lack. Not range-based (it is "now"). Two small aggregations, already indexed.

### 2.9 Low-stock count

Reuses the inventory low-stock list (`INVENTORY.md` §5) with `size = 1` → `totalElements`, plus the
out-of-stock part (`stockStatus = OUT`) as a second number. Not range-based. Cost: the stock list
aggregation over the shop's active products (unwind variants, compare to threshold); a few thousand
variants → tens of ms.

### Overview

`GET /analytics/overview?from&to` returns the headline numbers in one call (totals of 2.1, delivery
rate, RTO rate, courier success rate overall, outstanding COD total, low / out of stock counts),
each computed by the same code as its detail endpoint and served from the same cache entries.

---

## 3. Date handling (Asia/Dhaka)

- **What is stored**: every date in MongoDB is a UTC instant (`createdAt`, `deliveredAt`,
  `finishedAt`, ...). That is correct and stays so.
- **What the user means**: "5 November" means 5 November **in Dhaka** (UTC+6, no daylight saving),
  i.e. from `2026-11-04T18:00:00Z` up to (not including) `2026-11-05T18:00:00Z`.
- **Request**: `from` and `to` are dates without time (`YYYY-MM-DD`), both inclusive, read as Dhaka
  days. The server turns them into `[from 00:00 Dhaka, to + 1 day 00:00 Dhaka)` — exactly like the
  order list does (`ORDER.md` §8, `OrderRules.startOfDay / endOfDay`).
- **Buckets**: `$dateTrunc` with `timezone: "Asia/Dhaka"` cuts at Dhaka midnight (day), at the
  start of the Dhaka week (week, starting on **Saturday**, `startOfWeek: "saturday"`) and on the 1st of the Dhaka month (month).
  The bucket's start comes back as a UTC instant (e.g. `2026-11-04T18:00:00Z`) and is returned to
  the client as the Dhaka date `2026-11-05`.
- **Why the database does it**: grouping in UTC and shifting later would put every order between
  00:00 and 06:00 Dhaka on the previous day — the busiest evening hours of F-commerce are fine, but
  late-night orders would move, and month totals would differ from the seller's own count.
- **Empty buckets**: Java walks from the first to the last bucket in Dhaka dates and fills missing
  ones with zeros.
- **"Today"**: a range that includes today is incomplete by nature; the response says
  `partial: true` for the last bucket.
- **Tests**: seed orders at 23:30 and 00:30 Dhaka around a day / week / month boundary and check
  which bucket each lands in (§8).

---

## 4. Caching

- **Cache**: Caffeine cache `analytics` in `CacheConfig`, `expireAfterWrite` **2 min**, `maximumSize`
  5,000 entries (a response is a few KB; 5,000 ≈ a few MB).
- **Key**: `shopId + metric + from + to + granularity + options` (e.g. `top:by=revenue:level=variant:
  limit=10`). The `shopId` comes from `CurrentUser` — never from the request — and is **always part
  of the key**, so one shop can never be served another shop's cached numbers. Permissions are not
  part of the key: every analytics response needs the same `ANALYTICS_VIEW`.
- **What is cached**: the finished response DTO (immutable records), not pipeline cursors.
- **Eviction**: time only. No eviction on order / return / shipment writes: a write happens many
  times a minute in a busy shop, analytics may be 2 minutes behind. The response carries
  `computedAt`, and the page shows "Updated 1 min ago".
- **Ranges entirely in the past** use the same 2-minute TTL (decided: simple, and late status
  changes still show up quickly).
- **Not cached**: outstanding COD and low-stock count go through their own services (cheap, and
  they should be current); the overview caches its range-based parts only.
- **Single instance**: the cache is per instance (`DEPLOYMENT.md`); with two instances each has its
  own copy, which is harmless for a 2-minute TTL.

---

## 5. Endpoints

Base `/api/v1`, all `GET`, permission **`ANALYTICS_VIEW`** (new; default `SHOP_OWNER` and
`ACCOUNTANT`; one-time grant to existing users through `PermissionMigrations`). Shop from the JWT.

| Path | Query | Response |
|------|-------|----------|
| `/analytics/overview` | `from, to` | headline numbers (§2 Overview) |
| `/analytics/sales` | `from, to, granularity=day\|week\|month` | §2.1 / 2.2 series and totals |
| `/analytics/top-products` | `from, to, level=product\|variant, by=revenue\|quantity, limit (1–50, default 10)` | §2.3 rows |
| `/analytics/funnel` | `from, to` | §2.4 |
| `/analytics/sources` | `from, to` | §2.5 |
| `/analytics/returns` | `from, to` | §2.6 |
| `/analytics/couriers` | `from, to` | §2.7 |
| `/analytics/cod-outstanding` | — | §2.8 (same as `/cod/summary`, but needs `ANALYTICS_VIEW` instead of `COD_VIEW`) |
| `/analytics/stock` | — | §2.9 `{low, out}` |

Every range response has `{from, to, computedAt, ...}`.

**Default range**: `from` / `to` omitted → the last 30 Dhaka days including today.

**Validation** (`400 VALIDATION_FAILED` with the field):
- `from`, `to` both or neither, `YYYY-MM-DD`; `from ≤ to`; `to` not after today (Dhaka);
- `to − from + 1 ≤ 366` days (`from`);
- `granularity=day` → at most 92 days; `week` / `month` → at most 366 days;
- unknown `granularity` / `level` / `by` → `400`; `limit` out of range → `400`.

`PLATFORM_ADMIN` → `403` (no shop). Missing permission → `403 FORBIDDEN`.

---

## 6. Rules

- Read-only. No analytics code writes any collection (except the one-time backfill of §7).
- Every pipeline: first stage `$match` with `shopId` (from `CurrentUser`), then the date range.
  Enforced by a test that inspects every pipeline the repository builds.
- Integers only for money and counts; `$avg` results (time to deliver) are rounded to whole hours.
- Cancelled orders: excluded from sales, top products and averages; included in order counts and
  the funnel.
- Snapshot names: what the product was called when sold.

---

## 7. Backend structure and changes

```
com.sellerdesk.analytics
├── controller  AnalyticsController
├── service     AnalyticsService (one method per metric, @Cacheable), AnalyticsRange (parse,
│               validate, Dhaka instants, bucket list), Rates (basis points, rounding)
├── repository  AnalyticsQueryRepository (MongoTemplate pipelines; one method per metric)
└── dto         response records
```

Dependencies: `analytics → order` (read-only collection access through its own repository class:
see below), `→ cod` (outstanding), `→ inventory` (stock counts), `→ common`.

**Who reads what**: the pipelines read `orders`, `returns` and `shipments` directly from
`AnalyticsQueryRepository` (read-only, every query starting with `shopId`), rather than through each
module's service: an aggregation cannot be assembled from their single-record methods. This is a
documented, read-only exception to "only the owner module touches its collection"
(`ARCHITECTURE.md` §1); no analytics code ever writes them.

Changes in existing code:
1. `Order`: `deliveredAt`, `returnedAt`, `cancelledAt`, set in `OrderService.transitionInTransaction`;
   indexes `{shopId, deliveredAt}`, `{shopId, returnedAt}` (partial, field exists). One-time backfill
   from `statusHistory` (`migrations` marker, like `PermissionMigrations`; per shop in batches).
2. `Shipment`: index `{shopId, finishedAt}` (partial `finishedAt` exists).
3. `Permission.ANALYTICS_VIEW` + role defaults + `PermissionMigrations` grant.
4. `CacheConfig`: `analytics` cache.
5. Docs: `API.md`, `SCHEMA.md`, `SECURITY.md`, `SCOPE.md` (Analytics moves into scope).

---

## 8. Tests

**Seed data** (`AnalyticsSeed`, written straight to MongoDB with fixed dates, so every number is
known; shop A, and a shop B with different data):

| # | createdAt (Dhaka) | source | status path | total | items |
|---|-------------------|--------|-------------|-------|-------|
| 1 | 2026-11-02 10:00 | FACEBOOK | → DELIVERED 11-04 | ৳1,000 (100000) | TEE-M ×2 @ ৳450 |
| 2 | 2026-11-02 23:30 | MESSENGER | → DELIVERED 11-05 | ৳600 | CAP-1 ×1 @ ৳500 |
| 3 | 2026-11-03 00:30 | FACEBOOK | → RETURNED 11-06 (RTO) | ৳1,500 | TEE-M ×3 @ ৳450 |
| 4 | 2026-11-03 12:00 | WHATSAPP | PENDING → CANCELLED | ৳800 | TEE-L ×1 @ ৳700 |
| 5 | 2026-11-09 09:00 | FACEBOOK | PENDING | ৳500 | CAP-1 ×1 @ ৳400 |
| 6 | 2026-11-30 23:59 | PHONE | → DELIVERED 12-01 | ৳2,000 | TEE-L ×2 @ ৳900 |

No advance payments, so `codAmount = total`. Delivered / returned orders went through CONFIRMED,
PACKED, SHIPPED. Plus: one `AFTER_DELIVERY` return on order 1 created 11-08 (reason `WRONG_ITEM`,
loss ৳60), the RTO return of order 3 created 11-06 (`CUSTOMER_REFUSED`, loss ৳60), shipments for 1,
2, 3, 6 (1 and 2 delivered on 11-04 / 11-05, each booked 48 h earlier; 3 returned 11-06; 6
delivered 12-01; order 2 with `collectedAmount` ৳550 → `codMismatch`).

**Expected** (range 2026-11-01 .. 2026-11-30, `granularity=day`):
- order 2 (23:30 on the 2nd) is in bucket `2026-11-02`; order 3 (00:30 on the 3rd) in `2026-11-03`
  — not swapped, which UTC grouping would do for order 3;
- `orders = 6`, `cancelled = 1`, `sales = 100000+60000+150000+50000+200000 = 560000`;
- delivered in range: orders 1, 2 → `deliveredOrders = 2`, `deliveredRevenue = 160000` (order 6 is
  delivered on 12-01: outside the range);
- `averageOrderValue = 560000 / 5 = 112000`;
- 30 day buckets, 26 of them all zeros;
- `granularity=month`: one bucket `2026-11-01`; order 6 (23:59 on the 30th) is in November;
- top products by revenue (not cancelled): TEE-M `90000 + 135000 = 225000`, qty 5; TEE-L `180000`,
  qty 2; CAP-1 `50000 + 40000 = 90000`, qty 2 → order TEE-M, TEE-L, CAP-1;
- funnel (statuses ever reached by orders created in the range): created 6, confirmed 4, packed 4,
  shipped 4, delivered 3 (orders 1, 2, 6: order 6 was delivered after the range, but it is an order
  of the range), returned 1, cancelled 1, still open 1 (order 5);
- sources: FACEBOOK 3 orders / sales 300000 / delivered 1; MESSENGER 1 / 60000 / 1; WHATSAPP 1 / 0 / 0;
  PHONE 1 / 200000 / 0 (delivered on 12-01 but the status is DELIVERED → 1, per 2.5 definition);
  OTHER 0;
- returns: RTO rate = 1 returned / (2 delivered + 1 returned) = 3333 bp; after-delivery rate =
  1 / 2 = 5000 bp; by reason: WRONG_ITEM 1, CUSTOMER_REFUSED 1; total loss 12000;
- courier (finished in the range): delivered 2, returned 1 → success 6667 bp; 1 COD mismatch;
  collected = 100000 + 55000 = 155000; average delivery time 48 h (the seed sets each delivered
  shipment's `createdAt` exactly 48 h before its `finishedAt`).

**Other tests**:
- range validation: `from > to`, 367 days, `day` over 92 days, `to` in the future, bad dates → `400`;
- caching: two calls → one pipeline run (spy), a different range → a new run; the key contains the
  shop; after the TTL (with a ticker) → a new run;
- every repository pipeline's first stage is `$match` with `shopId` (inspect the built pipelines);
- `explain` on the sales and top-products pipelines: index `shopId_createdAt_id`, no collection scan;
- backfill: orders without `deliveredAt` get it from `statusHistory`; run twice → no change;
- permissions: owner and accountant `200`; moderator / packer `403`; admin `403`; no token `401`.

**`TenantIsolationTest` → `@Nested class Analytics`**: shop B has more and bigger orders on the same
days. A's numbers on every endpoint equal the seed expectations exactly (B's orders change nothing);
B's numbers include none of A's; a cached response for A is never returned to B (call A, then B with
the same range: B gets its own numbers).

A module is done only when these pass (CLAUDE.md).

---

## 9. Large data

- Every metric reads one shop's documents in one date range through an index that starts with
  `shopId` and the date. Cost grows with orders **in the range**, not with all data.
- Bounded by the 366-day limit; the heaviest pipeline (top products, `$unwind`) on a year of a
  very busy shop (100k orders) stays within a few hundred MB of index reads and ~1 s.
- `maxTimeMS: 5000` on every pipeline; a timeout → `503 ANALYTICS_TIMEOUT` ("try a shorter
  range"), never a hanging request. `allowDiskUse: false` (results are small groups).
- Plus the 2-minute cache.
- If a shop outgrows this: a nightly job writing per-day totals into `analytics_daily
  {shopId, day, ...}` (then a year is 365 small documents). Designed, not built.

---

## 10. Resolved questions

Decided on 2026-11-29 (all recommended defaults):

1. **Revenue**: by event date — sales on orders created in the range (not cancelled), delivered
   revenue on orders delivered in the range (§1, §2.1).
2. **Order dates**: new `deliveredAt` / `returnedAt` / `cancelledAt` with indexes and a one-time
   backfill from `statusHistory` (§1, §7).
3. **Top products**: orders not cancelled; revenue = item `lineTotal` before the order discount (§2.3).
4. **Week start**: Saturday (§3).
5. **Ranges**: at most 366 days; `day` buckets at most 92 days; default the last 30 days (§5).
6. **Cache**: 2 minutes for every range, time-based eviction only (§4).
7. **Return rates**: RTO rate on finished orders, after-delivery rate on delivered orders (§2.6).
8. **Average delivery time**: included, booking → delivered, whole hours (§2.7).
9. **Permission**: new `ANALYTICS_VIEW` (owner, accountant); the dashboard's money tiles stay under
   `REPORT_VIEW` (§5).
10. **CSV export**: later, not in this phase.
11. **Frontend**: separate task after the backend is built and tested.

No open questions remain.
