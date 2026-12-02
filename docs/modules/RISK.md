# Customer Risk module — Design (Phase 3)

Status: **design only** (2026-12-03). Not built yet. `SCOPE.md` lists "Customer risk score" as out
of scope; move it into scope when this module is released.

Related: `CUSTOMER.md` (customer `stats`), `ORDER.md` (order create), `RETURNS.md`, `AUDIT.md`
(flag changes are audited), `SECURITY.md`.

---

## 1. Purpose

Warn the seller, **while creating an order**, that a customer may refuse the parcel (RTO) or
cancel, so they can ask for an advance payment or call first. The score is **transparent**: every
point comes from a named rule with a reason the seller can read. The owner can also flag a customer
as "require advance" or "blocked".

Not a goal: machine learning, shared blacklists, or any data from other shops.

## 2. Decisions (and why)

| Decision | Why |
|----------|-----|
| Rule-based score `0–100`, sum of rule weights, capped at 100. | Easy to explain and test. The seller sees exactly why. |
| Levels `LOW` / `MEDIUM` / `HIGH` with thresholds from properties. | Different markets need tuning without a code change. |
| Weights, thresholds and rule parameters in `sellerdesk.risk.*` properties. | Required by the brief; defaults in `application.yml`. |
| **Only the shop's own data.** Every query has `shopId` from `TenantContext`. The same phone in another shop is never looked at. | Tenant isolation (`CLAUDE.md`). Cross-shop data would also leak who buys where. |
| Computed **on request**, not stored, except a **snapshot on the order** at creation. | The score changes as orders finish; the snapshot records what the seller saw. |
| Owner-only manual flag `NONE` / `REQUIRE_ADVANCE` / `BLOCKED` on the customer, audited. | A human decision beats the score; staff must not block customers. |
| The flag is **enforced at order create** (server side), not only shown. | A UI-only warning is easy to click past. |

## 3. Rules (defaults)

Inputs: the customer's `stats` (`totalOrders`, `deliveredOrders`, `returnedOrders`,
`cancelledOrders`), the new order's `codAmount` and `advancePaid`, and two small counts over the
shop's own `orders` for this `customerId`.

`finished = deliveredOrders + returnedOrders`.

| Code | Condition | Weight | Reason text (example) |
|------|-----------|--------|------------------------|
| `RTO_RATE_HIGH` | `finished ≥ minFinished (2)` and `returnedOrders / finished ≥ 50 %` | 40 | "3 of 5 delivered parcels were returned (60 %)" |
| `RTO_RATE_MEDIUM` | same, rate ≥ 25 % and < 50 % (exclusive with HIGH) | 20 | "1 of 4 parcels returned (25 %)" |
| `CANCEL_RATE_HIGH` | `totalOrders ≥ 2` and `cancelledOrders / totalOrders ≥ 50 %` | 15 | "2 of 3 orders cancelled" |
| `NEW_CUSTOMER` | `finished = 0` | 10 | "No delivered order yet" |
| `HIGH_COD` | `codAmount ≥ highCodAmount (500000 poisha = ৳5,000)` | 15 | "Cash on delivery ৳6,200 is above ৳5,000" |
| `NO_ADVANCE_HIGH_COD` | `HIGH_COD` and `advancePaid = 0` | 10 | "No advance on a high COD order" |
| `OPEN_ORDERS` | ≥ `openOrdersLimit (2)` orders of this customer in `PENDING`/`CONFIRMED`/`PACKED`/`SHIPPED` | 10 | "2 other orders are still open" |
| `RECENT_RETURN` | an order of this customer `RETURNED` with `returnedAt` in the last `recentReturnDays (30)` days | 10 | "Returned a parcel 12 days ago" |

Percentages use integer arithmetic: `returned × 100 ≥ threshold × finished` (no floating point).

Score = `min(100, Σ weights of matching rules)`.
Levels: `score ≥ highThreshold (60)` → `HIGH`; `≥ mediumThreshold (30)` → `MEDIUM`; else `LOW`.

A **new phone** with no customer yet (order form before the customer exists) → only
`NEW_CUSTOMER`, `HIGH_COD`, `NO_ADVANCE_HIGH_COD` can match.

### 3.1 Manual flag

| Flag | Effect at order create (`POST /orders`) |
|------|-----------------------------------------|
| `NONE` | none |
| `REQUIRE_ADVANCE` | `advancePaid ≥ deliveryCharge` required (minimum ৳1 if `deliveryCharge = 0`), else `409 RISK_ADVANCE_REQUIRED` |
| `BLOCKED` | order rejected: `409 RISK_CUSTOMER_BLOCKED` |

The flag is shown as an extra reason (`FLAG_REQUIRE_ADVANCE`, `FLAG_BLOCKED`) and forces
`level = HIGH` in the response; it adds no points. Editing an existing order does not re-check the
flag (only create).

## 4. Data model

No new collection.

### 4.1 `customers` (new optional field)

| Field | Type | Notes |
|-------|------|-------|
| `riskFlag` | Object | missing = `NONE` |
| `riskFlag.flag` | String | `REQUIRE_ADVANCE`, `BLOCKED` (field removed when set to `NONE`) |
| `riskFlag.reason` | String | ≤ 300, required when setting a flag |
| `riskFlag.setBy`, `setByName`, `setAt` | ObjectId, String, Date | |

### 4.2 `orders` (new optional field)

| Field | Type | Notes |
|-------|------|-------|
| `riskSnapshot` | Object | written once at create: `{score, level, reasons: [{code, weight}], flag, rulesVersion}` |

`rulesVersion` = a short hash of the active weight/threshold configuration, so later readers know
which settings produced the number.

### 4.3 Indexes

Existing customer indexes start with `shopId`; no new customer index (flag is read with the customer
by id). Orders, if not present yet (check `Order.java` first):
- `{ shopId: 1, customerId: 1, status: 1 }`: open-orders count.
- `{ shopId: 1, customerId: 1, returnedAt: -1 }` partial (`returnedAt` exists): recent return.

## 5. Endpoints

Base `/api/v1`. Shop from the JWT. Another shop's customer id → `404`.

| Method | Path | Permission | Body / query → response |
|--------|------|------------|-------------------------|
| POST | `/risk/preview` | `ORDER_CREATE` | `{customerId? , phone?, codAmount, advancePaid}` (one of customerId / phone) → `RiskResponse`. Read-only; used live by the order form |
| GET | `/customers/{id}/risk` | `CUSTOMER_VIEW` | → `RiskResponse` (no COD rules, since there is no order) |
| PUT | `/customers/{id}/risk-flag` | `SHOP_OWNER` role | `{flag: NONE\|REQUIRE_ADVANCE\|BLOCKED, reason?}` → `CustomerResponse` (with `riskFlag`). Audited `CUSTOMER_RISK_FLAG_SET` / `..._CLEARED` |

`RiskResponse {score, level, reasons: [{code, weight, text}], flag, computedAt}`.

`phone` is normalized with the existing `common/phone` helpers and looked up **in this shop only**.
`OrderResponse` gains `riskSnapshot` (for users with `ORDER_VIEW`). `CustomerResponse` gains
`riskFlag`.

Errors: `400 VALIDATION_FAILED` (no customerId and no phone, negative amounts, reason missing for a
flag); `404 NOT_FOUND`; `403` for staff on the flag endpoint and for `PLATFORM_ADMIN`;
`409 RISK_ADVANCE_REQUIRED`, `409 RISK_CUSTOMER_BLOCKED` on `POST /orders`.

## 6. Configuration

```yaml
sellerdesk:
  risk:
    min-finished: 2
    high-cod-amount: 500000          # poisha
    open-orders-limit: 2
    recent-return-days: 30
    thresholds: { medium: 30, high: 60 }
    weights:
      RTO_RATE_HIGH: 40
      RTO_RATE_MEDIUM: 20
      CANCEL_RATE_HIGH: 15
      NEW_CUSTOMER: 10
      HIGH_COD: 15
      NO_ADVANCE_HIGH_COD: 10
      OPEN_ORDERS: 10
      RECENT_RETURN: 10
    rates: { rto-high-percent: 50, rto-medium-percent: 25, cancel-high-percent: 50 }
```

Validated at startup (`@Validated` record in `AppProperties`): weights `0–100`, `0 < medium < high
≤ 100`, percents `1–100`. A weight of `0` turns a rule off. Reason texts live in code
(`RiskReasons`), not in properties.

**New env variables: none.** (Spring can still override any value with
`SELLERDESK_RISK_*` variables if ever needed.)

## 7. Rules for the implementer

1. `RiskService` is pure logic over a `RiskInputs` record (`RiskCalculator`, unit-tested), plus a
   thin loader that reads the customer by `{_id, shopId}` and runs the two counts with `shopId`.
2. `OrderService.create` calls the loader + calculator **inside** its existing flow, enforces the
   flag, and stores `riskSnapshot`. A risk calculation error (bug, timeout) must not block order
   creation: log a warning and store no snapshot. **Flag enforcement is not optional**: if the
   customer cannot be read, order create already fails as today.
3. No caching (two indexed counts per call are cheap).
4. Money and rates are integers.

## 8. Failure handling

| Failure | Behaviour |
|---------|-----------|
| Calculation throws during order create | order created, no `riskSnapshot`, warning logged |
| Preview called with unknown phone | score of a new customer (not `404`) |
| Preview called with another shop's `customerId` | `404` |
| Flag set concurrently by two owners | customer `@Version` → `409 CONCURRENT_MODIFICATION` |
| Invalid properties | startup fails with a clear message |
| Audit write fails | flag still saved (`AUDIT.md` rule) |

## 9. Test plan

Unit (`RiskCalculatorTest`):
- Each rule alone at, just below and just above its threshold (e.g. 1 of 2 = 50 % → `RTO_RATE_HIGH`;
  1 of 3 = 33 % → `RTO_RATE_MEDIUM`; 1 of 5 = 20 % → none).
- `RTO_RATE_HIGH` and `RTO_RATE_MEDIUM` never both.
- Cap at 100; level boundaries 29/30/59/60.
- Flags force `HIGH` and add their reason; weight `0` disables a rule.
- Hand example: customer 5 finished, 3 returned (60 %) → 40; COD ৳6,000, no advance → +15 +10;
  1 return 10 days ago → +10 → **75, HIGH**.

Service / integration (`RiskIntegrationTest extends MongoIntegrationTestBase`):
- Order create stores `riskSnapshot`; `REQUIRE_ADVANCE` without advance → `409`; with advance ≥
  delivery charge → `201`; `BLOCKED` → `409`, no stock reserved, no order written.
- Flag endpoint: owner `200`, moderator/accountant/packer `403`, admin `403`; an audit entry is
  written.
- Preview by phone finds the customer of this shop only.
- Properties override in a test profile changes the score.

`TenantIsolationTest` → `@Nested class Risk`:
- Shop B's customer id on `GET /customers/{id}/risk`, `PUT /customers/{id}/risk-flag`,
  `POST /risk/preview` → `404`; B's flag unchanged.
- **Same phone in shop A and B**: B's customer has 5 returns; A's preview for that phone shows a new
  customer (no B data counted).
- `shopId` in the flag body is ignored.

## 10. Assumptions

1. "Owner can mark" = role `SHOP_OWNER` only (not a grantable permission), like `AUDIT.md`.
2. `REQUIRE_ADVANCE` means at least the delivery charge, because that is what an RTO costs the seller.
3. Preview needs `ORDER_CREATE` (it is part of the order form); the customer risk view needs
   `CUSTOMER_VIEW`.
4. Customer `stats` are accurate (maintained by `CustomerService.record*` today); the risk module
   does not recount history.
5. No notification is sent for HIGH risk orders in this phase.
6. Default weights are a starting point; owners cannot edit them per shop in this phase (platform
   properties only).

## 11. Files and classes to reuse

Backend (existing):
- `customer/model/Customer`, `CustomerStats`, `customer/service/CustomerService`, `OrderCustomer`,
  `NewOrderCustomer` (customer resolution during order create).
- `order/service/OrderService` (hook point in create), `order/model/Order`, `OrderStatus`.
- `common/phone/BdPhone` / `BdMobile` (normalize phone).
- `common/security/CurrentUser`, `TenantContext`, `TenantCriteria`.
- `common/config/AppProperties` (add `Risk` record), `ClockConfig` (`Clock` for "last 30 days").
- `common/error/BusinessRuleException` (the two `409` codes), `GlobalExceptionHandler`.
- `@Audited` from `AUDIT.md` (build AUDIT first).
- Tests: `MongoIntegrationTestBase`, `TenantIsolationTest`.

Backend (new): `com.sellerdesk.customer.service.{RiskCalculator, RiskInputs, RiskReasons, RiskService}`,
`customer.controller.RiskController`, `customer.dto.{RiskResponse, RiskPreviewRequest,
RiskFlagRequest}`, `customer.model.{RiskFlag, RiskLevel}`, `order.model.RiskSnapshot`.
(Risk lives in the `customer` feature: it is a property of the customer.)

Frontend: `api/customers.ts` (add `previewRisk`, `getCustomerRisk`, `setRiskFlag`); a shared
`RiskBadge` built on `components/ui/StatusPill` (add to `/design` page first, per `docs/UI.md`);
order create form shows the badge and the reasons list (debounced preview on customer / COD
change); customer detail shows risk + owner-only flag `Modal`.

Docs to update when built: `API.md`, `SCHEMA.md` (`riskFlag`, `riskSnapshot`), `SCOPE.md`,
`CUSTOMER.md`, `ORDER.md`.
