# Expense and Profit module — Design (Phase 3)

What the seller really earned in a period: delivered sales, minus what the goods cost, minus what
the courier kept, minus what returns lost, minus the shop's own expenses (ads, packaging, salary,
rent, ...). Plus the expense book those expenses are recorded in.

Status: **backend built** (2026-11-30): packages `com.sellerdesk.expense` and `com.sellerdesk.profit`,
plus the `unitCost` snapshots in `order` and `returns`. Built as designed, with three small
implementation choices: returns are classified in Java (`ProfitCalculator`, §5.2) instead of a
`$group`; the summary's excluded blocks are flat objects (§7.2); the range parsing and basis-point
rounding reuse `AnalyticsRange` and `Rates` from Analytics. Frontend: separate task. `SCOPE.md` still
lists Expenses as out of scope until the module is released.

Related: `ANALYTICS.md` (same date, range, cache and pipeline rules; this module follows them),
`ORDER.md` §2 (order items are snapshots), `PRODUCT.md` (variant `costPrice`), `RETURNS.md` §2
(`returnShippingLoss`, item conditions), `COD.md` §2 (shipment fees), `SECURITY.md` §3–§4,
`SCHEMA.md` §1 (money in poisha), §10 (indexes start with `shopId`).

---

## 1. Decisions (and why)

Decided with the owner on 2026-11-30 (see also §10).

| Decision | Why |
|----------|-----|
| **Expenses are a new tenant collection `expenses`**, soft-deleted with an `archived` flag. | Business data is never hard-deleted (`SCHEMA.md` §1). A wrong expense is archived and drops out of every total, but stays visible for audit. |
| **Order items get a `unitCost` snapshot** (copied from the variant's `costPrice` when the item is added), like `unitPrice`. | Profit must use what the goods cost **when they were sold**. Re-reading today's `costPrice` would silently rewrite last month's profit every time a cost changes. |
| **No backfill of old orders** (decided). Old orders and items whose variant had no `costPrice` have `unitCost` = unknown (`null` / missing). Unknown is **never** treated as `0`. | An invented cost is worse than a visible gap. `0` is a real cost only when the variant's `costPrice` was explicitly `0`. |
| **A delivered order with unknown cost or unknown courier fees is excluded as a whole** (decided): its revenue, cost and fees all leave the profit number and are reported in a separate "not included" block with the reason. | Profit is exact for the orders it covers. Counting the revenue of an order whose cost is unknown would overstate profit; counting missing fees as `0` would too. The seller sees how much was left out and why. |
| **Return fee = `returns.returnShippingLoss`** (decided), never `shipments.returnFee` as well. | One source for every return (courier RTO and after-delivery). For RTO it defaults to the courier's fee and staff can correct it, so adding both would count the fee twice. |
| **The cost of damaged and missing units counts only for RTO returns.** | An RTO order was never delivered, so its goods are not in cost of goods sold; damaged units and units the courier lost are a new loss. An after-delivery return belongs to an order that is already in revenue and cost of goods sold; adding its cost again would count it twice. Refunds for after-delivery returns are not tracked today (`RETURNS.md`); a later `refundAmount` will handle them (§10.1). |
| **Two new permissions** (decided): `PROFIT_VIEW` (profit, margins, expense lists) and `EXPENSE_MANAGE` (create, edit, archive expenses). Both default to `SHOP_OWNER` and `ACCOUNTANT`. | Same split as `COD_VIEW` / `COD_MANAGE`: an owner can let someone see profit without letting them change the numbers behind it. |
| **Computed on request with aggregation pipelines**, every one starting with `$match {shopId, <date range>}` on an index that starts with `shopId`. | Same as Analytics (`ANALYTICS.md` §1): correct, no second copy of the data, fast enough for one shop's orders in a year. |
| **Money is `long` poisha, integer arithmetic only. Margins are integer basis points** (10000 = 100 %), rounded half up. Profit is signed (a loss is negative). | `SCHEMA.md` §1. No `double` anywhere. |
| **Asia/Dhaka days; at most 366 days per request.** | Same as Analytics (`ANALYTICS.md` §3, §5). |
| **2-minute per-shop cache; an expense write evicts that shop's profit results at once.** | The seller who just typed an expense opens the profit page next and must see it. Order, return and fee changes keep the time-based 2 minutes, like Analytics (§6). |

---

## 2. `expenses` collection

Owner: `expense` (new feature package `com.sellerdesk.expense`). Tenant-owned.

| Field | Type | Req | Notes |
|-------|------|-----|-------|
| `_id` | ObjectId | Y | |
| `shopId` | ObjectId | Y | from the JWT, never from the request |
| `category` | String | Y | `ADS`, `PACKAGING`, `SALARY`, `RENT`, `UTILITIES`, `OTHER` |
| `amount` | Int64 | Y | poisha, `1`–`1,000,000,000` (৳1 crore) |
| `expenseDate` | Date | Y | the Dhaka day the expense belongs to, stored as the UTC instant of 00:00 Dhaka (`2026-11-15` → `2026-11-14T18:00:00Z`). Not in the future (Dhaka today), not before `2020-01-01` |
| `note` | String | N | ≤ 500, trimmed; required for `OTHER` (§10.7) |
| `requestId` | String | N | client UUID of the create (lowercase), idempotency |
| `archived` | Boolean | Y | `false` at create; `true` = excluded from every total and from the default list |
| `archivedAt`, `archivedBy`, `archivedByName` | | N | set by archive |
| `createdBy`, `createdByName` | ObjectId, String | Y | |
| `updatedBy`, `updatedByName` | ObjectId, String | N | last edit |
| `version`, `createdAt`, `updatedAt` | | Y | `@Version`: a stale edit → `409 CONCURRENT_MODIFICATION` |

**Why `expenseDate` is a `Date` and not a `"YYYY-MM-DD"` string**: every other date is a UTC
instant, so the same range code (`[from 00:00 Dhaka, to + 1 day 00:00 Dhaka)`) and `$dateTrunc` with
`timezone: "Asia/Dhaka"` work unchanged. The server always stores exactly Dhaka midnight, and the API
only ever shows the Dhaka date.

**Indexes** (all start with `shopId`):
- `{ shopId: 1, archived: 1, expenseDate: -1, _id: -1 }`: default list (not archived, newest first) and
  totals in a date range.
- `{ shopId: 1, archived: 1, category: 1, expenseDate: -1, _id: -1 }`: list filtered by category.
- `{ shopId: 1, requestId: 1 }` **unique**, partial (`requestId` exists): idempotent create.

The list sorts by `expenseDate, _id` (`_id` breaks ties) and both list indexes end with exactly these,
so no in-memory sort (checked with `explain`, like `OrderListIntegrationTest`).

**Writes**: insert once; edits and archive are conditional updates on `{_id, shopId, version}` (edit)
or `{_id, shopId, archived: false}` (archive). Never deleted.

---

## 3. Cost of goods

### 3.1 What exists today (checked 2026-11-30)

- **Variant `costPrice`**: exists, `Int64` poisha, **optional** (`SCHEMA.md` §6, `PRODUCT.md`).
  Shown only to users with `REPORT_VIEW`.
- **Order items**: snapshot `unitPrice`, names, SKU; **no cost** (`order.model.OrderItem`).
- **Return items**: snapshot `unitPrice`; **no cost** (`returns.model.ReturnItem`).

So the cost a sold item had at the time is not recorded anywhere yet.

### 3.2 New fields

| Where | Field | Type | Set when | Notes |
|-------|-------|------|----------|-------|
| `orders.items[]` | `unitCost` | Int64, nullable | the item is added: order create, or a new item in a PENDING edit | copy of the variant's `costPrice` at that moment; `null` if the variant had none |
| `returns.items[]` | `unitCost` | Int64, nullable | the return is created | copy of the order item's `unitCost` (`null` stays `null`) |

Rules (same as `unitPrice`, `ORDER.md` §2):
- An existing item keeps its snapshot through PENDING edits (quantity changes keep `unitCost`).
- A later `costPrice` change never touches existing orders or returns.
- `costPrice` = `0` → `unitCost` = `0`: a real, known cost (for example a free gift).
- No `costPrice` → `unitCost` = `null`: unknown.

### 3.3 Old data

- **No migration** (decided §1). Orders and returns written before this release have no `unitCost`
  field; code reads a missing field exactly like `null` = unknown.
- Nothing else changes for old documents: they still load, list and transition as before. The new
  field is only read by this module.
- An order is **costed** when every item has a non-null `unitCost`. One unknown item makes the whole
  order uncosted (`COST_UNKNOWN`); it is never priced with a partial cost.

### 3.4 Visibility

`unitCost` is a cost price: `OrderResponse` / `ReturnResponse` include it only for users with
`REPORT_VIEW` (the same mapper rule that hides `costPrice` today, `SECURITY.md`). Everyone else gets
the same response as today.

---

## 4. Profit formula

All amounts are integer poisha. `R = [from, to]` in Dhaka days, inclusive, turned into the UTC
instants `[from 00:00 Dhaka, to + 1 day 00:00 Dhaka)` (§6).

```
netProfit = revenue
          − costOfGoods
          − courierCharges − codFees
          − returnFees − damagedCost − missingCost
          − expenses
grossProfit = revenue − costOfGoods
```

### 4.1 Where each part comes from

| Part | Collection | Field(s) | Which documents | Date that decides the period |
|------|------------|----------|-----------------|------------------------------|
| `revenue` | `orders` | `total` (= `subtotal − discount + deliveryCharge`) | `status = DELIVERED`, **included** (§4.2) | `orders.deliveredAt` |
| `costOfGoods` | `orders` | Σ `items.unitCost × items.quantity` | same orders as revenue | `orders.deliveredAt` |
| `courierCharges` | `shipments` | `courierCharge` | the order's shipment with `status = DELIVERED` (same `shopId`, `orderId`) | the order's `deliveredAt` |
| `codFees` | `shipments` | `codFee` | same shipment | the order's `deliveredAt` |
| `returnFees` | `returns` | `returnShippingLoss` | `status` `RECEIVED` or `CLOSED`, **included** (§4.3) | `returns.receivedAt`; for a return closed straight from `EXPECTED` (never received): `closedAt` |
| `damagedCost` | `returns` | Σ `items.damagedQuantity × items.unitCost` | same returns, **`kind = RTO` only** | same as `returnFees` |
| `missingCost` | `returns` | Σ `items.missingQuantity × items.unitCost` | same returns, **`kind = RTO` only** | same as `returnFees` |
| `expenses` | `expenses` | `amount` | `archived = false` | `expenses.expenseDate` |

- **Cancelled orders** never have `deliveredAt`, so they never enter revenue, cost or fees.
- **RTO orders** (`RETURNED`) were never delivered: no revenue, no cost of goods, no delivery
  charge or COD fee. Their loss is the return fee and the damaged and missing units (§4.3).
- **Restockable units are not a loss** (they are back on the shelf).
- The **courier fee date** is the order's `deliveredAt`, not the shipment's `finishedAt`, so an
  order's revenue and its fees always fall in the same period.
- An order can have several shipments (failed or cancelled bookings stay as history); only the one
  with `status = DELIVERED` carries fees. At most one exists per order (one active shipment).

### 4.2 Delivered orders: included or excluded

An order delivered in R is **included** when both are true:
- it is **costed** (every item has `unitCost`, §3.3);
- it has a `DELIVERED` shipment with both `courierCharge` and `codFee` set.

Otherwise it is **excluded as a whole** (decided §1), with every reason that applies:

| Reason | When | How the seller fixes it |
|--------|------|-------------------------|
| `COST_UNKNOWN` | an item has no `unitCost` (variant had no `costPrice`, or an order from before this release) | set `costPrice` for future orders; old orders stay excluded (§10.4) |
| `FEES_UNKNOWN` | no `DELIVERED` shipment (shipped by hand), or `courierCharge` / `codFee` missing | enter the fees on the COD "missing fees" list (`COD.md` §5); orders shipped by hand stay excluded (§10.8) |

Excluded orders are reported as `{count, revenue}` in total and per reason (an order with both
reasons counts once in the total and once under each reason).

### 4.3 Returns: included or excluded

A return counts in the period of its loss date (§4.1) when it is `RECEIVED` or `CLOSED` and:
- `returnShippingLoss` is set (`RETURNS.md`: required before `CLOSED`, optional while `RECEIVED`);
- for `kind = RTO`: every item with `damagedQuantity > 0` or `missingQuantity > 0` has `unitCost`.

Otherwise it is excluded as a whole and reported: `LOSS_NOT_ENTERED` or `COST_UNKNOWN`.
`EXPECTED` returns have no loss yet; they are reported as `pending` (count only).

| Return | `returnFees` | `damagedCost` | `missingCost` |
|--------|--------------|---------------|---------------|
| `RTO`, received | `returnShippingLoss` | Σ `damagedQuantity × unitCost` | Σ `missingQuantity × unitCost` |
| `RTO`, closed from `EXPECTED` (never received) | `returnShippingLoss` | `0` | `0` (no condition recorded) |
| `AFTER_DELIVERY` | `returnShippingLoss` | `0` | `0`: the goods are already in `costOfGoods` of the delivered order (§1) |

After-delivery returns counted in the period are also reported as `afterDeliveryReturns {count,
units}` (information only): their refunds are not tracked yet (§10.1).

### 4.4 Margins

- `grossMarginBasisPoints = grossProfit × 10000 / revenue`, rounded half up; `null` when `revenue = 0`.
- Per product / variant (§5.3): `grossProfit = Σ lineTotal − Σ unitCost × quantity`, margin on
  `Σ lineTotal`. `lineTotal` is before the order discount (not split across items, like
  `ANALYTICS.md` §2.3) and delivery charges and courier fees are not split per product (§10.5).

---

## 5. Pipelines

Every pipeline: first stage `$match` with `shopId` from `CurrentUser`, then the date range; every
`$lookup` sub-pipeline also matches `shopId`. `maxTimeMS: 5000`, `allowDiskUse: false`.

### 5.1 Delivered orders (summary)

**Collection** `orders`. **Index** `{shopId, deliveredAt}` (exists, partial).

```
$match   {shopId: S, deliveredAt: {$gte: R.start, $lt: R.end}, status: "DELIVERED"}
$project {total: 1,
          costed: {$allElementsTrue: [{$map: {input: "$items",
                    in: {$ne: [{$ifNull: ["$$this.unitCost", null]}, null]}}}]},
          cogs:   {$sum: {$map: {input: "$items",
                    in: {$multiply: [{$ifNull: ["$$this.unitCost", 0]}, "$$this.quantity"]}}}}}
$lookup  {from: "shipments", let: {o: "$_id"}, as: "ship", pipeline: [
            {$match: {shopId: S, status: "DELIVERED", $expr: {$eq: ["$orderId", "$$o"]}}},
            {$project: {courierCharge: 1, codFee: 1}}, {$limit: 1}]}          // index {shopId, orderId, createdAt}
$set     {ship: {$first: "$ship"}}
$set     {feesKnown: {$and: [{$ne: [{$ifNull: ["$ship.courierCharge", null]}, null]},
                             {$ne: [{$ifNull: ["$ship.codFee", null]}, null]}]}}
$group   {_id: {costed: "$costed", feesKnown: "$feesKnown"},
          orders: {$sum: 1}, revenue: {$sum: "$total"}, cogs: {$sum: "$cogs"},
          courierCharges: {$sum: {$ifNull: ["$ship.courierCharge", 0]}},
          codFees: {$sum: {$ifNull: ["$ship.codFee", 0]}}}
```

At most four groups come back; Java takes `{costed: true, feesKnown: true}` as included and reports
the others as excluded per reason. `cogs` of an uncosted group is never used.

### 5.2 Returns and expenses

```
returns:  $match {shopId: S, status: {$in: ["RECEIVED", "CLOSED"]},
                  $or: [{receivedAt: R}, {receivedAt: {$exists: false}, closedAt: R}]}
          → per return: kind, returnShippingLoss, damaged cost, missing cost (RTO only),
            any unknown unitCost on a damaged or missing RTO item
          → read as small documents and classified in Java by ProfitCalculator into included /
            LOSS_NOT_ENTERED / COST_UNKNOWN (returns are a few % of orders; the rules are easier to
            unit-test in Java than in a $group)
          (indexes: new {shopId, receivedAt} and {shopId, closedAt}, both partial: field exists)
          pending: count {shopId, status: "EXPECTED"}  (index {shopId, status, createdAt, _id})

expenses: $match {shopId: S, archived: false, expenseDate: R}
          $group {_id: "$category", total: {$sum: "$amount"}, count: {$sum: 1}}
          (index {shopId, archived, expenseDate, _id})
```

### 5.3 Per-product margin

```
$match   {shopId: S, deliveredAt: R, status: "DELIVERED"}
$match   {items: {$not: {$elemMatch: {$or: [{unitCost: null}, {unitCost: {$exists: false}}]}}}}   // costed orders only
$unwind  "$items"
$group   {_id: "$items.productId" | "$items.variantId",
          name: {$first: ...}, sku: {$first: ...},
          quantity: {$sum: "$items.quantity"}, revenue: {$sum: "$items.lineTotal"},
          cost: {$sum: {$multiply: ["$items.unitCost", "$items.quantity"]}}}
$set     {grossProfit: {$subtract: ["$revenue", "$cost"]}}
$sort    {grossProfit: -1, _id: 1} | {revenue: -1, _id: 1} | {marginBasisPoints...: computed in Java}
$limit   N (1–50, default 20)
```

Uses **costed** orders delivered in R, whether or not their courier fees are known (fees are not split
per product, so they do not affect an item's margin: §10.6). Uncosted orders are reported per
product as `{excludedUnits, excludedRevenue}` by a second small group over the uncosted orders, so a
product whose cost is missing is visible instead of silently absent.

---

## 6. Dates, ranges, caching

### 6.1 Asia/Dhaka

Same rules as `ANALYTICS.md` §3:
- `from`, `to` are `YYYY-MM-DD`, both inclusive, read as Dhaka days →
  `[from 00:00 Dhaka, to + 1 day 00:00 Dhaka)`.
- An order delivered at 23:30 Dhaka on 31 October is `2026-10-31T17:30:00Z`: October, not November.
- `expenseDate` is stored as Dhaka midnight, so "the expense of 15 November" is in any range that
  contains 15 November, whatever the server's timezone.
- No code uses the JVM default timezone (`ZoneId.systemDefault()`, `LocalDate.now()` without a zone):
  always `ZoneId.of("Asia/Dhaka")` through the existing `OrderRules.startOfDay / endOfDay` helpers.
  Tests run in both Asia/Dhaka and UTC (§8).

### 6.2 Range limits

- `from` / `to` both or neither; omitted → the last 30 Dhaka days including today.
- `from ≤ to`; `to` not after today (Dhaka); at most **366 days**.
- A range that includes today returns `partial: true` (today is not finished).
- Errors → `400 VALIDATION_FAILED` with the field.

### 6.3 Cache

- Caffeine cache `profit` in `CacheConfig`: `expireAfterWrite` **2 min**, `maximumSize` 5,000.
- **Key**: `shopId + ":" + generation(shopId) + ":" + endpoint + params`
  (e.g. `64a…:3:summary:2026-11-01:2026-11-30`). `shopId` comes from `CurrentUser`, never from the
  request, and is always part of the key: one shop can never be served another shop's numbers.
- **Eviction on expense writes**: `ProfitCacheGenerations` keeps a per-shop counter in memory
  (`ConcurrentHashMap<String, AtomicLong>`). After an expense create / edit / archive **commits**,
  the shop's counter goes up by one; every later read builds a new key and misses the cache, and the
  old entries simply expire. Only that shop is affected. (Caffeine cannot delete "all keys starting with
  shop S" cheaply; a counter in the key does the same job.)
- **Time-only** for order, return and shipment-fee changes (2 min), like Analytics: they happen many
  times a minute in a busy shop.
- **Not cached**: expense list and expense by id (always current).
- Responses carry `computedAt`.
- Per instance (one instance today, `DEPLOYMENT.md`); with two instances, the other one may be up to
  2 minutes behind after an expense write.

---

## 7. Endpoints

Base `/api/v1`. Shop from the JWT. `PLATFORM_ADMIN` → `403`. Missing permission → `403 FORBIDDEN`.
Another shop's id → `404 NOT_FOUND` (never `403`).

### 7.1 Expenses

| Method | Path | Permission | Body / query → response |
|--------|------|------------|-------------------------|
| POST | `/expenses` | `EXPENSE_MANAGE` | `{requestId (UUID), category, amount, expenseDate (YYYY-MM-DD), note?}` → `201 ExpenseResponse`. Same `requestId` + same body → `200` with the existing expense; same `requestId` + different body → `409 REQUEST_ID_REUSED` |
| GET | `/expenses` | `PROFIT_VIEW` or `EXPENSE_MANAGE` | `?from&to&category&archived=false\|true\|all (default false)&page&size (≤ 100)` → page of `ExpenseResponse`, `expenseDate` desc, `_id` desc; plus `totalAmount` of the filter |
| GET | `/expenses/{id}` | `PROFIT_VIEW` or `EXPENSE_MANAGE` | → `ExpenseResponse` |
| PATCH | `/expenses/{id}` | `EXPENSE_MANAGE` | `{category?, amount?, expenseDate?, note?, version}` → `ExpenseResponse`. Archived → `409 EXPENSE_ARCHIVED`; stale version → `409 CONCURRENT_MODIFICATION` |
| POST | `/expenses/{id}/archive` | `EXPENSE_MANAGE` | `{}` → `ExpenseResponse` (`archived: true`). Already archived → `200`, no change |

`ExpenseResponse {id, category, amount, expenseDate, note, archived, archivedAt, archivedByName,
createdByName, createdAt, updatedByName, updatedAt, version}`. A `shopId` in any body is ignored.

Validation (`400 VALIDATION_FAILED`): unknown fields ignored; `amount` 1–1,000,000,000; `expenseDate`
not in the future, not before 2020-01-01; `note` ≤ 500 and required for `OTHER`; `requestId` a UUID.
Unknown `category` or a decimal `amount` → `400 MALFORMED_REQUEST`.

### 7.2 Profit (all `GET`, `PROFIT_VIEW`)

| Path | Query | Response |
|------|-------|----------|
| `/profit/summary` | `from, to` | `ProfitSummary` (below) |
| `/profit/products` | `from, to, level=product\|variant (default product), sort=grossProfit\|revenue\|margin (default grossProfit), limit (1–50, default 20)` | `{rows: [{productId, variantId?, name, variantName?, sku?, quantity, revenue, cost, grossProfit, marginBasisPoints}], uncosted: [{productId, variantId?, name, excludedUnits, excludedRevenue}]}` |
| `/profit/expenses-by-category` | `from, to` | `{categories: [{category, total, count}] (all six, zeros included), total, count}` |
| `/profit/excluded-orders` | `from, to, reason=COST_UNKNOWN\|FEES_UNKNOWN (optional), page, size (≤ 100)` | page of `{orderId, orderNumber, deliveredAt, total, reasons[]}`, `deliveredAt` desc, so the seller can see and fix what is missing |

```
ProfitSummary {
  from, to, computedAt, partial,
  revenue, costOfGoods, grossProfit, grossMarginBasisPoints,
  courierCharges, codFees,
  returnFees, damagedCost, missingCost,
  expenses,
  netProfit,
  includedOrders,
  excludedOrders:  {count, revenue, costUnknown: {count, revenue}, feesUnknown: {count, revenue}},
  includedReturns,
  excludedReturns: {count, lossNotEntered, costUnknown},
  pendingReturns,
  afterDeliveryReturns: {count, units}          // information only: refunds not tracked yet (§10.1)
}
```

### 7.3 Error codes (new)

| Case | Status | Code |
|------|--------|------|
| Edit an archived expense | 409 | `EXPENSE_ARCHIVED` |
| Pipeline over `maxTimeMS` | 503 | `PROFIT_TIMEOUT` ("try a shorter range") |

Existing codes reused: `VALIDATION_FAILED`, `MALFORMED_REQUEST`, `NOT_FOUND`, `FORBIDDEN`,
`CONCURRENT_MODIFICATION`, `REQUEST_ID_REUSED`.

---

## 8. Backend structure and changes

```
com.sellerdesk.expense
├── controller  ExpenseController
├── service     ExpenseService, ExpenseErrors
├── repository  ExpenseRepository
├── dto         CreateExpenseRequest, UpdateExpenseRequest, ExpenseResponse
└── model       Expense, ExpenseCategory

com.sellerdesk.profit
├── controller  ProfitController
├── service     ProfitService (@Cacheable per endpoint), ProfitCalculator (pure: parts → summary,
│               margins, rounding), ProfitCacheGenerations
├── repository  ProfitQueryRepository (MongoTemplate pipelines, read-only)
└── dto         ProfitSummary, ProductMarginRow, CategoryTotal, ExcludedOrderRow
```

`ProfitQueryRepository` reads `orders`, `shipments`, `returns` and `expenses` directly, read-only,
the same documented exception Analytics uses (`ANALYTICS.md` §7, `ARCHITECTURE.md` §1).

Changes in existing code:
1. `OrderItem.unitCost` (nullable `Long`); `OrderService` copies the variant's `costPrice` on create
   and for new items in a PENDING edit (the product lookup it already does returns `costPrice`).
2. `ReturnItem.unitCost`; `ReturnService` copies it from the order item on create.
3. `OrderMapper` / `ReturnMapper`: `unitCost` only with `REPORT_VIEW` (§3.4).
4. `returns` indexes `{shopId, receivedAt}`, `{shopId, closedAt}` (partial, field exists).
5. `Permission.PROFIT_VIEW`, `Permission.EXPENSE_MANAGE`; role defaults `SHOP_OWNER` (all) and
   `ACCOUNTANT`; one-time grant to existing users in `PermissionMigrations`
   (`2026-12-xx-profit-permissions` marker).
6. `CacheConfig`: `profit` cache.
7. Docs: `API.md`, `SCHEMA.md` (`expenses`, new fields and indexes), `SECURITY.md` (permissions,
   `unitCost` visibility), `SCOPE.md` (Expenses into scope), `ORDER.md` / `RETURNS.md` (`unitCost`).

No change to how orders, returns or shipments are written except the new snapshot fields.

---

## 9. Tests

### 9.1 Worked example (verify by hand)

Range **2026-11-01 .. 2026-11-30**, shop A. Every order is inside Dhaka (delivery charge ৳60 =
`6000`), no advance payment (`codAmount = total`, `collectedAmount = codAmount`), mock fees: courier
charge `6000`, COD fee `(collected + 50) / 100`.

**Variants**

| SKU | price | costPrice |
|-----|-------|-----------|
| TEE | 50000 (৳500) | 30000 (৳300) |
| CAP | 40000 (৳400) | 25000 (৳250) |
| MUG | 30000 (৳300) | none |

**Orders**

| # | Items | Subtotal | Discount | Total | What happens (Dhaka time) | Shipment fees |
|---|-------|----------|----------|-------|---------------------------|---------------|
| O1 | TEE ×4 | 200000 | 5000 | 201000 | delivered 2026-11-04 10:00 | charge 6000, COD fee 2010 |
| O2 | CAP ×1, TEE ×1 | 90000 | 0 | 96000 | delivered 2026-11-10 15:00 | 6000, 960 |
| O3 | MUG ×1 | 30000 | 0 | 36000 | delivered 2026-11-12 | 6000, 360 |
| O4 | TEE ×1 | 50000 | 0 | 56000 | delivered 2026-11-15, **shipped by hand** (no shipment) | — |
| O5 | TEE ×3 | 150000 | 0 | 156000 | shipped, **RETURNED** (RTO) 2026-11-18 | return fee 6000 |
| O6 | CAP ×2 | 80000 | 0 | 86000 | created 2026-11-05, **CANCELLED** | — |
| O7 | TEE ×1 | 50000 | 0 | 56000 | delivered **2026-10-31 23:30** (= `2026-10-31T17:30:00Z`) | 6000, 560 |
| O8 | CAP ×1 | 40000 | 0 | 46000 | delivered **2026-11-30 23:59** (= `2026-11-30T17:59:00Z`) | 6000, 460 |

COD fees: O1 `(201000 + 50) / 100 = 2010`, O2 `(96000 + 50) / 100 = 960`, O8 `(46000 + 50) / 100 = 460`.

**Returns**

| Return | Order | Kind | Status | Items | `returnShippingLoss` | Loss date |
|--------|-------|------|--------|-------|----------------------|-----------|
| R1 | O5 | RTO | RECEIVED | TEE expected 3: restockable 2, damaged 1 | 6000 | received 2026-11-20 |
| R2 | O1 | AFTER_DELIVERY | RECEIVED | TEE expected 1: damaged 1 | 6000 | received 2026-11-08 |
| R3 | O2 | AFTER_DELIVERY | EXPECTED | CAP expected 1 | — | — |

**Expenses**

| Expense | Category | Date | Amount | Archived |
|---------|----------|------|--------|----------|
| E1 | ADS | 2026-11-01 | 30000 | no |
| E2 | PACKAGING | 2026-11-15 | 5000 | no |
| E3 | RENT | 2026-11-30 | 20000 | no |
| E4 | SALARY | 2026-11-20 | 50000 | **yes** |
| E5 | UTILITIES | 2026-10-31 | 30000 | no (outside the range) |

**Expected `/profit/summary?from=2026-11-01&to=2026-11-30`**

| Line | Calculation | Value |
|------|-------------|-------|
| Included orders | O1, O2, O8 (O3 cost unknown, O4 fees unknown, O5 RTO, O6 cancelled, O7 October) | 3 |
| `revenue` | 201000 + 96000 + 46000 | **343000** |
| `costOfGoods` | O1 4 × 30000 + O2 (25000 + 30000) + O8 25000 = 120000 + 55000 + 25000 | **200000** |
| `grossProfit` | 343000 − 200000 | **143000** |
| `grossMarginBasisPoints` | 143000 × 10000 / 343000 = 4169.09 → | **4169** |
| `courierCharges` | 3 × 6000 | **18000** |
| `codFees` | 2010 + 960 + 460 | **3430** |
| `returnFees` | R1 6000 + R2 6000 | **12000** |
| `damagedCost` | R1 (RTO): 1 × 30000; R2 (after delivery): 0, already in O1's cost | **30000** |
| `missingCost` | R1: 0 missing units | **0** |
| `expenses` | E1 30000 + E2 5000 + E3 20000 (E4 archived, E5 October) | **55000** |
| **`netProfit`** | 343000 − 200000 − 18000 − 3430 − 12000 − 30000 − 0 − 55000 | **24570** |
| `excludedOrders` | O3 `COST_UNKNOWN` 36000; O4 `FEES_UNKNOWN` 56000 | count 2, revenue 92000 |
| `includedReturns` / `pendingReturns` | R1, R2 / R3 | 2 / 1 |
| `afterDeliveryReturns` | R2 | count 1, units 1 |

Check of the subtraction: 200000 + 18000 + 3430 + 12000 + 30000 + 0 + 55000 = 318430;
343000 − 318430 = **24570** (৳245.70).

**Expected `/profit/products?level=product&from=2026-11-01&to=2026-11-30`** (costed orders O1, O2,
O4, O8; O4 is included here because its fees do not matter per product, §5.3):

| Product | Quantity | Revenue (Σ lineTotal) | Cost | Gross profit | Margin |
|---------|----------|-----------------------|------|--------------|--------|
| TEE | 4 + 1 + 1 = 6 | 200000 + 50000 + 50000 = 300000 | 6 × 30000 = 180000 | 120000 | 4000 bp |
| CAP | 1 + 1 = 2 | 40000 + 40000 = 80000 | 2 × 25000 = 50000 | 30000 | 3750 bp |

`uncosted`: MUG, excludedUnits 1, excludedRevenue 30000.

**Expected `/profit/expenses-by-category`**: ADS 30000 (1), PACKAGING 5000 (1), RENT 20000 (1),
SALARY 0 (0), UTILITIES 0 (0), OTHER 0 (0); total 55000, count 3.

**Boundary checks inside the example**: O7 (23:30 Dhaka on 31 October) is out, O8 (23:59 Dhaka on
30 November) is in, E5 (31 October) is out, E3 (30 November) is in. The whole example runs with the
JVM in **Asia/Dhaka and in UTC** and must give the same numbers (CI runs UTC).

**Range `2026-10-31 .. 2026-10-31`**: revenue 56000 (O7), cost 30000, courier 6000, COD fee 560,
expenses 30000 (E5) → net `56000 − 30000 − 6000 − 560 − 30000 = −10560` (a loss is negative).

### 9.2 Unit tests (service layer)

- `ProfitCalculator`: the worked example's parts → every summary field above; margin rounding
  (half up, `revenue = 0` → `null`); negative profit.
- Missing units: an RTO return received with TEE expected 3 → restockable 1, damaged 1, missing 1,
  loss 6000 → `returnFees 6000`, `damagedCost 30000`, `missingCost 30000` (total loss 66000); the same
  split on an `AFTER_DELIVERY` return → only `returnFees 6000`.
- `ExpenseService`: create, idempotent create (same body → same expense; different body → `409`),
  edit with version, edit archived → `409 EXPENSE_ARCHIVED`, archive twice → no change; validation.
- Snapshot: create copies `costPrice` to `unitCost`; no `costPrice` → `null` (not `0`); `costPrice 0`
  → `0`; PENDING edit keeps an existing item's `unitCost`, a new item takes today's `costPrice`; a
  later `costPrice` change does not touch the order; return create copies `unitCost`.
- `ProfitCacheGenerations`: an expense write bumps only that shop's counter, and only after commit
  (a rolled-back write changes nothing).

### 9.3 Integration tests

- The worked example (seeded through the API where practical, dates set directly), every endpoint,
  in both timezones.
- An old order without the `unitCost` field → `COST_UNKNOWN`, never cost `0`.
- A `RECEIVED` return without `returnShippingLoss` → `LOSS_NOT_ENTERED`, not counted.
- Fees entered later through `PATCH /cod/shipments/{id}/fees` → the order moves from
  `FEES_UNKNOWN` to included (after the cache TTL, or immediately with the cache bypassed in tests).
- Cache: two calls → one pipeline run; an expense create → the next summary call recomputes and
  includes it; an order change within 2 minutes → still the cached value (time-only by design).
- Range validation: `from > to`, 367 days, `to` in the future, bad date → `400`.
- Every pipeline's first stage is `$match` with `shopId`; every `$lookup` matches `shopId`.
- `explain`: summary uses `{shopId, deliveredAt}`; expense list uses its index with no in-memory sort.
- Permissions: owner and accountant `200` everywhere; moderator and packer `403`; a user with only
  `EXPENSE_MANAGE` can list and edit expenses but gets `403` on `/profit/*`; a user with only
  `PROFIT_VIEW` gets `403` on expense writes; admin `403`; no token `401`.
- `unitCost` appears in order and return responses only for `REPORT_VIEW`.

### 9.4 `TenantIsolationTest` → `@Nested class Expenses` and `@Nested class Profit`

Shop B has the same SKUs, bigger orders and expenses on the same days.
- B's expense by id from A: `GET`, `PATCH`, `POST /archive` → `404`, and B's expense is unchanged.
- `GET /expenses` (every filter) shows only A's expenses; `totalAmount` is A's.
- `shopId` in a create or edit body is ignored (the expense belongs to A).
- A's `requestId` reused by B creates B's own expense (idempotency is per shop).
- Every `/profit/*` endpoint returns exactly the worked-example numbers for A (B's data changes
  nothing); B's numbers contain none of A's.
- Cache: A's summary, then B's summary for the same range → B gets its own numbers; an expense write
  in A does not change B's cache generation.

The module is done only when these pass (CLAUDE.md).

---

## 10. Resolved questions

Decided on 2026-11-30. Questions A–D before the draft; 1–12 on the draft (all recommended answers).

- **A. Return fee**: `returns.returnShippingLoss` only, never `shipments.returnFee` as well (§1, §4.1).
- **B. Old orders**: no backfill; unknown cost stays unknown, never `0` (§3.3).
- **C. Unknown cost or courier fees**: the whole order leaves profit and is reported per reason (§4.2).
- **D. Permissions**: `PROFIT_VIEW` and `EXPENSE_MANAGE`, owner and accountant by default (§1, §7).

1. **Refunds on after-delivery returns**: not in this phase. Revenue and cost of goods of the
   delivered order stay as they are; the summary reports `afterDeliveryReturns {count, units}`.
   Later: `refundAmount` on returns, subtracted from profit, plus the cost of restockable units
   reversed.
2. **Missing units** (`missingQuantity`, lost by the courier): a loss like damaged units, for RTO
   returns only (`missingCost`, §4.3).
3. **Revenue on partial delivery** (`codMismatch`): `orders.total`; the shortfall belongs to COD
   reconciliation.
4. **Unknown `unitCost`**: never filled automatically (not at `SHIPPED` either).
5. **Order discount in per-product margin**: not split across items (like Analytics top products).
6. **Per-product margin**: all costed orders delivered in the range, whatever their fees (§5.3).
7. **Expense note**: required for `OTHER` only.
8. **Orders shipped by hand**: stay `FEES_UNKNOWN`; no fee entry on the order.
9. **Unarchive**: not offered; create a new expense instead.
10. **Recurring expenses**: later, not in this phase.
11. **Amount limit**: ৳1 crore per expense (`1,000,000,000` poisha).
12. **Frontend**: a separate task after the backend is built and tested.

No open questions remain.

---

## 11. Phase 3 hand-off (for the implementing agent)

This section completes the Phase 3 doc template (purpose §0/intro, data model §2–§3, endpoints §7,
rules §4–§6, tests §9). Backend and a first frontend (`features/profit`, `features/expenses`) exist.
The next agent **does not rebuild** them: it checks them against this doc, fixes any gap, and keeps
every test green.

### 11.1 Short hand-check example (taka, verify by hand first)

| Line | Taka |
|------|------|
| Revenue of DELIVERED orders (items − discount + delivery charge) | 10,600 |
| − Cost of goods sold (Σ `unitCost × quantity`) | 6,000 |
| − Courier delivery charge | 600 |
| − COD fee | 106 |
| − Return fee (`returnShippingLoss`) | 120 |
| − Cost of DAMAGED items (RTO return; restockable items = no loss) | 200 |
| − Expenses (not archived) | 1,300 |
| **= Net profit** | **2,274** |

Check: 6,000 + 600 + 106 + 120 + 200 + 1,300 = 8,326; 10,600 − 8,326 = 2,274.
In poisha: `1060000 − 600000 − 60000 − 10600 − 12000 − 20000 − 130000 = 227400`.
Add this as a `ProfitCalculatorTest` case (parts in, `netProfit = 227400` out) if it is not there yet.

### 11.2 Failure handling

| Failure | Behaviour |
|---------|-----------|
| Pipeline exceeds `maxTimeMS` (5 s) | `503 PROFIT_TIMEOUT`, nothing cached |
| Order item without `unitCost` | order excluded as `COST_UNKNOWN`, never cost `0` (§4.2) |
| Delivered order without fees | excluded as `FEES_UNKNOWN` (§4.2) |
| Return without `returnShippingLoss` | excluded as `LOSS_NOT_ENTERED` (§4.3) |
| `revenue = 0` | `grossMarginBasisPoints = null`, UI shows "—" |
| Concurrent expense edit | `409 CONCURRENT_MODIFICATION`; UI reloads and asks to retry |
| Duplicate create (network retry) | same `requestId` → `200` with existing expense |
| Expense write rolled back | cache generation not bumped (after-commit only) |
| Any other error | global handler, standard `ApiError` body |

### 11.3 New environment variables

**None.** Cache TTL and limits are constants / `application.yml` values with defaults.

### 11.4 Files and classes to reuse (do not duplicate)

Backend:
- `common/security/CurrentUser`, `TenantContext`, `TenantCriteria`: shop id from the JWT only.
- `common/error/*` (`AppException`, `BusinessRuleException`, `ResourceNotFoundException`,
  `GlobalExceptionHandler`, `ApiError`): every error.
- `common/dto/PageResponse`: paged lists.
- `common/transaction/TransactionRunner`: multi-document writes.
- `common/config/CacheConfig`: register caches here.
- Analytics `AnalyticsRange` (range parsing, Dhaka boundaries) and `Rates` (basis points).
- `order/model/OrderItem.unitCost`, `returns/model/ReturnItem.unitCost`.
- `expense/**`, `profit/**` (existing packages).
- `auth/service/PermissionMigrations`: one-time permission grants.
- Tests: `testsupport/MongoIntegrationTestBase`, `TenantIsolationTest` (`assertHiddenFromOtherShop`).

Frontend:
- `api/client.ts`, `api/profit.ts`, `api/expenses.ts`; `lib/apiError.ts`.
- `features/profit/*`, `features/expenses/*`, `routes/RequirePermission.tsx`.
- `components/ui`: `StatCard`, `Table`, `DateRangePicker`, `MoneyInput`, `Select`, `Modal`,
  `ConfirmDialog`, `EmptyState`, `Skeleton`, `Alert`, `Pagination`, `PageHeader`, `Card`.
- Money shown with the existing poisha → taka formatter in `lib` (never floats in state).

### 11.5 Assumptions

1. The existing, owner-approved design (§1, §10) wins over the shorter Phase 3 brief where they
   differ: **missing** units on RTO returns count like damaged units, and damaged cost counts only
   for **RTO** returns (an after-delivery return's cost is already in COGS).
2. "Courier charges" = shipment `courierCharge` + `codFee` of the order's DELIVERED shipment.
3. Permission for "owner and ACCOUNTANT" is split into `PROFIT_VIEW` and `EXPENSE_MANAGE`, both
   default for those two roles (already built).
4. `unitCost` snapshot exists already; no backfill of old orders.
5. Phase 3 work on this module is verification and gap-fixing only, not a rewrite.
6. Audit of expense changes (create / edit / archive) is added by `AUDIT.md` (`@Audited`), not here.
