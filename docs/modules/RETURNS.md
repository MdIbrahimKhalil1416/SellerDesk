# Returns module — Design (Phase 2)

Records every parcel or item that comes back from a customer, decides per item whether it goes
back on the shelf, and keeps the order, the stock and the customer counters in step. Two kinds
of returns:

- **Return to origin (RTO)**: the courier could not deliver (customer refused, unreachable) and
  brings the whole parcel back. Created **automatically** when a shipment becomes `RETURNED`.
- **Return after delivery**: the customer received the parcel and sends some or all items back
  (wrong item, damaged). Created **manually** by staff for a `DELIVERED` order.

A manual return is also possible for a `SHIPPED` order (courier typed by hand, Phase 1 style);
it counts as RTO.

Status: **backend and frontend built** (2026-11-29). Backend package `com.sellerdesk.returns`, frontend
`features/returns` (`/returns`, `/returns/:id`, Returns card on the order page).
Built as designed, with these small differences (also reflected below):
- old orders get `returnableQuantity` lazily (set to `quantity` on their first return) instead
  of a startup migration;
- `RETURN` movements have their own index `{shopId, returnId}` (partial);
- the order response shows `items[].returnableQuantity` but no list of returns: the order page
  reads `GET /orders/{id}/returns` (so `order` does not depend on `returns`);
- the sweep looks back 7 days and pages through all returned shipments in that window;
- there is no ArchUnit test in the project yet, so no ArchUnit rule was added.
Backend package `com.sellerdesk.returns` (`return` is a Java keyword, so the package uses the
plural), frontend `features/returns`.

Related: `ORDER.md` §4 (status machine, current `POST /orders/{id}/return`), §6 (transactions),
§7 (customer counters); `INVENTORY.md` §3–4 (`RETURN` movement, `restockReturn`); `COURIER.md`
§3 (shipment status), §5 (`SystemActorScope`, order effects), §7; `CUSTOMER.md` §5 (counter API);
`SECURITY.md` §3–5; `SCHEMA.md` §10–11; `SCOPE.md` (Returns is listed as Phase 2: move it into
scope when this is built).

---

## 1. Decisions (and why)

Decided 2026-11-29 (§11).

| Decision | Why |
|----------|-----|
| **One `returns` document per return event**, separate from the order. An order can have several returns (e.g. one item now, another next week). | The order is the sale; a return is its own event with its own status, items, condition and money loss. Keeping it separate keeps the order document small and its status machine unchanged. |
| **Status `EXPECTED → RECEIVED → CLOSED`.** `EXPECTED` = we know it is coming back; `RECEIVED` = staff opened the parcel and recorded each item's condition; `CLOSED` = the money side (return shipping loss) is final and nothing can change any more. `EXPECTED → CLOSED` is allowed with a required note (parcel lost, created by mistake): no restock, the units stay claimed. | Matches what happens in the shop: the courier says "returned" days before the parcel is back on the seller's table. Stock moves only when a person has checked the items. A lost parcel must be closable, but its units must not be returnable a second time. |
| **Units not in the parcel are `missingQuantity`** (`expected − restockable − damaged`): not restocked, stay claimed. | The seller can claim them from the courier; the number is visible on the return. |
| **Stock moves only at `RECEIVED`, and only for `RESTOCKABLE` units**, through `InventoryService.restockReturn` (movement type `RETURN`). `DAMAGED` units are recorded on the return but never restocked. | Same rule as Phase 1 (`INVENTORY.md` §1): a damaged item must not be sold again. The units already left `onHand` with the `DEDUCT` at shipping, so "not restocked" needs no movement. |
| **Receive is one conditional update `{_id, shopId, status: EXPECTED}` in one transaction with the restock.** A second receive finds the return already `RECEIVED` and changes nothing. | Same idempotency pattern as order transitions (`ORDER.md` §4). A double click, a retry after a timeout, or two people receiving the same parcel can never restock twice. |
| **Over-return is blocked on the order itself**: each order item gets a stored `returnableQuantity` (starts at `quantity`). Creating a return does a conditional `$inc −q` with `returnableQuantity ≥ q`, inside the return's transaction, through `OrderService`. | Same trick as `stock.available` (`INVENTORY.md` §1): check and change in one database operation, so two parallel returns for the same order can never together return more than was sold. A "sum all earlier returns, then insert" check has a race gap. |
| **Partial returns**: a return lists only the variants and quantities coming back. A received line can be split by condition (2 restockable + 1 damaged of the same variant). | Real case: customer keeps 2 of 3 items; or one of three T-shirts is torn. |
| **Auto-create via an after-commit event** `ShipmentReturnedEvent` from `courier`, handled by `returns` in its **own new transaction**. Unique index on `{shopId, shipmentId}` makes a repeated event harmless; an hourly sweep creates returns that were missed. | The shipment update (courier's fact) must never fail or roll back because of a returns problem. After-commit decouples them. The cost is that a crash between commit and listener could lose the event; the unique index plus the sweep close that gap. |
| **The order changes only through `OrderService`**, stock only through `InventoryService`, counters only through `CustomerService`. `returns` never writes `orders`, `products`, `stock_movements` or `customers`. | `ARCHITECTURE.md` §1: one owner per collection. |
| **For a `SHIPPED` order, the order becomes `RETURNED` when the return is created** (`EXPECTED`), without restock; stock follows at `RECEIVED`. | The courier's `RETURNED` is final: no COD will be collected. The order leaves the "Shipped" tab at once and `returnedOrders` is counted. Stock waits until a person has the parcel in hand. |
| **A `DELIVERED` order stays `DELIVERED`.** Its return is tracked on the return record and in `items[].returnableQuantity`. | `DELIVERED` stays terminal (`ORDER.md` §1). The sale happened; a later return is a separate event. |
| **The existing `POST /orders/{id}/return` is routed through Returns**: it creates a return and receives it in one transaction. | Two separate ways to restock the same order would allow a double restock (order return + return receive). One path, one rule. |
| **Money stays `long` poisha.** `returnShippingLoss` defaults to the shipment's `courierFee` when the courier reported it, else empty; staff can change it, and it is required before `CLOSED`. | Same rule as everywhere (`SCHEMA.md` §2). Couriers charge a return fee that differs per courier and area; the seller knows the real number from the courier's payout report. |
| **New permissions `RETURN_VIEW` and `RETURN_MANAGE`.** | Packers open the returned parcels, but they do not have `ORDER_CLOSE`. A separate permission lets the owner give "receive returns" without "close orders". |
| **No return window.** Any `DELIVERED` order can get a return. | Each seller has their own policy; the system does not enforce one. |
| **`RETURN` movements carry `returnId`.** | The movement log links straight to the return, not only to the order (an order can have several returns). |
| **Item data is a snapshot** (`sku`, `productName`, `variantName`, `unitPrice`) copied from the order item. | The return screen and later reports show what was sold, even if the product is renamed or archived. |

---

## 2. Data: `returns` (tenant-owned, owner `returns`)

| Field | Type | Req | Notes |
|-------|------|-----|-------|
| `_id` | ObjectId | Y | |
| `shopId` | ObjectId | Y | from the JWT (or, in the event listener / sweep, from the shipment, §4) |
| `orderId` | ObjectId | Y | → `orders._id`, same shop |
| `orderNumber` | String | Y | display snapshot, `SD-1042` |
| `customerId` | ObjectId | Y | snapshot from the order, for counters and the customer page |
| `customerName`, `customerPhone` | String | Y | snapshot, so the list needs no join |
| `shipmentId` | ObjectId | N | → `shipments._id`; set for auto returns (RTO), `null` for manual ones |
| `kind` | String | Y | `RTO` (order was `SHIPPED`) or `AFTER_DELIVERY` (order was `DELIVERED`); decided by the server from the order status |
| `source` | String | Y | `COURIER` (auto) or `MANUAL` |
| `status` | String | Y | `EXPECTED`, `RECEIVED`, `CLOSED` |
| `reason` | String | Y | `CUSTOMER_REFUSED`, `UNREACHABLE`, `WRONG_ITEM`, `DAMAGED`, `OTHER` |
| `items` | Array\<ReturnItem\> | Y | 1–50, one entry per variant, unique `variantId` |
| `returnShippingLoss` | Int64 | N | poisha, `0`–`500000`; `null` = not entered yet. Editable until `CLOSED` |
| `notes` | String | N | ≤ 1000; required when `reason = OTHER` |
| `requestId` | String | N | client UUID on manual create (idempotency) |
| `createdBy`, `createdByName` | ObjectId, String | Y | user, or the system actor `"Courier (Mock)"` for auto returns |
| `receivedBy`, `receivedByName`, `receivedAt` | ObjectId, String, Date | N | set at `RECEIVED` |
| `closedBy`, `closedByName`, `closedAt` | ObjectId, String, Date | N | set at `CLOSED` |
| `version` | Int64 | Y | `@Version`; bumped by every write |
| `createdAt`, `updatedAt` | Date | Y | |

**`ReturnItem`**:

| Field | Type | Req | Notes |
|-------|------|-----|-------|
| `productId`, `variantId` | ObjectId | Y | from the order item, never from the client |
| `sku`, `productName`, `variantName` | String | Y | snapshot from the order item |
| `unitPrice` | Int64 | Y | snapshot, poisha (shows the value of a damaged item) |
| `expectedQuantity` | Int32 | Y | `1`–order item `quantity`; claimed from `returnableQuantity` at create |
| `restockableQuantity` | Int32 | N | set at `RECEIVED` |
| `damagedQuantity` | Int32 | N | set at `RECEIVED` |
| `missingQuantity` | Int32 | N | set at `RECEIVED` = `expected − restockable − damaged`; not restocked, stays claimed |

The user's "items with variantId, quantity, condition" is stored per variant as counts per
condition, so one variant with mixed conditions is one entry, not two.

**Rules on the numbers:** `restockable + damaged ≤ expected`, all `≥ 0`.

### Indexes (all start with `shopId`, `SCHEMA.md` §10)

1. `{shopId: 1, status: 1, createdAt: -1, _id: -1}`: list tabs ("all `EXPECTED`"), status + date.
2. `{shopId: 1, createdAt: -1, _id: -1}`: default list, date range.
3. `{shopId: 1, orderId: 1, createdAt: -1}`: returns of one order (order page), `GET /orders/{id}/returns`.
4. `{shopId: 1, shipmentId: 1}` **unique, partial (`shipmentId` exists)**: at most one return per
   returned shipment, so a repeated event or a sweep can never create a second one.
5. `{shopId: 1, requestId: 1}` **unique, partial (`requestId` exists)**: idempotent manual create.
6. `{shopId: 1, reason: 1, createdAt: -1, _id: -1}`: reason filter (reports: "how many refused").
7. `{shopId: 1, customerId: 1, createdAt: -1}`: returns of one customer (later risk score).

Combined filters (status + reason) use #1 and filter the rest; one shop's returns are a small
set. `ReturnListIntegrationTest` runs `explain` on each filter: index starting with `shopId`, no
collection scan, no in-memory sort.

### Changes on `orders` (owned by `order`)

- `items[].returnableQuantity` (Int32): `quantity` at create and on every `PENDING` edit;
  decreased by every return create. Existing documents without it count it as `quantity`; the
  first return of such an order sets it (`OrderQueryRepository.claimReturnable`), so no
  cross-shop migration is needed.
- `items[].returnedRestocked` (Boolean, Phase 1) stays for old orders; new returns do not set it.
- New index not needed: the claim filter uses `{_id, shopId}`.

---

## 3. Status machine

```
              receive (per-item condition)          close
EXPECTED ───────────────────────────────► RECEIVED ─────────► CLOSED
    │                                                          ▲
    └──────────── close without receive (note required) ──────┘
```

| From → To | Endpoint | Stock | Order (via `OrderService`) | Customer (via `CustomerService`) |
|-----------|----------|-------|----------------------------|----------------------------------|
| (create) → `EXPECTED`, order `SHIPPED` | event / `POST /orders/{id}/returns` | none | claim `returnableQuantity`; `SHIPPED → RETURNED` (history note = reason) | `recordReturned` (`returnedOrders +1`) |
| (create) → `EXPECTED`, order `DELIVERED` | `POST /orders/{id}/returns` | none | claim `returnableQuantity` only | `recordReturnAfterDelivery` on the first return of the order (§5) |
| `EXPECTED → RECEIVED` | `POST /returns/{id}/receive` | `restockReturn` for `restockableQuantity > 0` lines only | none | none |
| `RECEIVED → CLOSED` | `POST /returns/{id}/close` | none | none | none |
| `EXPECTED → CLOSED` | `POST /returns/{id}/close` (`notes` required) | none; units stay claimed | none | none |

- Same status again (receive a `RECEIVED` return, close a `CLOSED` one) → `200` with the current
  return, nothing changes (idempotent, like orders).
- Any other move → `409 INVALID_RETURN_STATUS` (message names the current status). Example:
  receive a `CLOSED` return.
- `CLOSED` is terminal: no field can change.

---

## 4. Triggers

### a) Automatic: shipment becomes `RETURNED`

```
courier: ShipmentEventApplier (webhook / track / sweep), inside its transaction
  → status RETURNED saved
  → events.publishEvent(new ShipmentReturnedEvent(shopId, shipmentId, orderId, courierFee))
commit
returns: ReturnCreationListener  @TransactionalEventListener(AFTER_COMMIT)
  → SystemActorScope.runAs(event.shopId, Actor.courier(provider), () ->
        TransactionRunner.runNew(() -> returnService.createFromShipment(event)))
```

- **New transaction is required.** In the `AFTER_COMMIT` phase the old transaction is finished
  but still bound to the thread; writes must run in `REQUIRES_NEW` or they are not committed.
  `TransactionRunner` gets a `runNew(...)` variant (new `TransactionTemplate` with
  `PROPAGATION_REQUIRES_NEW`).
- **Tenant from the event, which comes from our own shipment record**, never from a request
  body (`COURIER.md` §5). The listener sets the scope itself; it does not rely on whatever
  context the webhook thread still has.
- **`createFromShipment`**, one transaction:
  1. Return with `{shopId, shipmentId}` exists → done (repeat event).
  2. Load the order (`OrderService.forReturn(orderId)`). Order not `SHIPPED` (already returned by
     hand through `/return` or a manual create, or `DELIVERED` / `CANCELLED`) → no return, log a
     warning, done. A manual create running at the same moment also writes the order document,
     so the two transactions conflict, one is retried, and it then sees `RETURNED` and stops.
  3. Order `SHIPPED`: `expectedQuantity` = every item's remaining `returnableQuantity` (a whole
     parcel came back), `reason = CUSTOMER_REFUSED` (staff can change it with `PATCH` until
     `CLOSED`), `returnShippingLoss = courierFee` if known.
  4. Claim quantities and move the order (`OrderService.applyReturnCreated`, `MANDATORY`), insert
     the return. `DuplicateKeyException` on index #4 (parallel event + sweep) → re-read, done.
- **Never fails the courier.** The listener catches every exception and logs it with
  `shipmentId`; the sweep retries.
- **Sweep** (`ReturnCreationSweeper`, `@Scheduled` hourly): `courier` exposes
  `ShipmentRoutingRepository.findReturnedSince(...)` (cross-shop, routing only, returns
  `(shipmentId, shopId)`), returns checks index #4 per shop and creates the missing ones in
  `runAs`. Pages of 200, looks back 7 days (`ReturnJobs`, off with
  `sellerdesk.returns.jobs-enabled=false`). Courier index `{status, updatedAt}` partial
  `status: RETURNED` serves it.

`ShipmentReturnedEvent` lives in `courier.service` (published there). `returns → courier` is a
new dependency; `courier` does not know `returns`.

### b) Manual: delivered (or shipped) order

`POST /orders/{id}/returns` with `{requestId, reason, items: [{variantId, quantity}], notes?,
returnShippingLoss?}`:

1. Load the order `{_id, shopId}` → `404` if missing or another shop's.
2. Order must be `DELIVERED` (`kind = AFTER_DELIVERY`) or `SHIPPED` (`kind = RTO`); else
   `409 ORDER_NOT_RETURNABLE`. No time limit after delivery. For `SHIPPED`:
   - an **active** courier shipment → `409 SHIPMENT_ACTIVE` (the courier still has the parcel;
     its `RETURNED` event will create the return);
   - the latest shipment is `RETURNED` → the return gets that `shipmentId` (index #4 then stops
     the event or the sweep from creating a second one) and its `courierFee` as default loss;
   - the order becomes `RETURNED` in the same transaction (§5).
3. Each `variantId` must be in the order → else `404` on `items[i].variantId` (another shop's
   variant id is not in this order either, so it is the same `404`).
4. Same `requestId` → same return (`200`); different body → `409 REQUEST_ID_REUSED`.
5. One transaction: claim quantities (`409 RETURN_QUANTITY_EXCEEDED` with `fieldErrors
   items[i].quantity`, message `"TSHIRT-M: ordered 3, already returned 2, requested 2"`),
   insert the return (`EXPECTED`), customer counter (§5).

---

## 5. Order, stock and customer effects

### Stock (only at `RECEIVED`)

```
TransactionRunner.run(() -> {
  1. load return {_id, shopId}                          → 404
  2. status RECEIVED / CLOSED?                          → RECEIVED: return as is (idempotent);
                                                          CLOSED: 409 INVALID_RETURN_STATUS
  3. validate lines: each variantId in the return, restockable + damaged ≤ expected
  4. updateFirst {_id, shopId, status: EXPECTED}
       $set status RECEIVED, items.$[].restockable/damaged/missing, receivedBy/At, notes?, loss?
     matched 0                                          → changed meanwhile: re-read, go to 2
  5. InventoryService.restockReturn(lines with restockableQuantity > 0, OrderRef(orderId, number), returnId)
})
```

- Status update (4) before the stock call (5), like orders: a parallel second receive conflicts
  on the return document, is retried, finds `RECEIVED` and stops. **No double restock possible.**
- All lines `DAMAGED` → no `restockReturn` call, no movement.
- `STOCK_LIMIT_EXCEEDED` from inventory (onHand > 1,000,000) → whole receive rolls back.
- Movements get `orderId` / `orderNumber` as today, plus the new `returnId` (`INVENTORY.md` §3:
  optional ObjectId, set only on `RETURN` movements; `GET /inventory/movements?returnId=` filter,
  index `{shopId, returnId}` partial).

### Order

New `OrderService` methods (`@Transactional(propagation = MANDATORY)`, shop from `CurrentUser`):

```java
OrderForReturn forReturn(String orderId);    // status, customerId, items {variantId, productId, sku, names, unitPrice, quantity, returnableQuantity}
void applyReturnCreated(String orderId, List<StockLine> claimed, ReturnReason reason);
     // per line: updateFirst {_id, shopId, items: {$elemMatch: {variantId, returnableQuantity: {$gte: q}}}}
     //           $inc items.$.returnableQuantity −q          → no match: RETURN_QUANTITY_EXCEEDED
     // if status SHIPPED: SHIPPED → RETURNED (history, returnReason), no stock, recordReturned
```

- The existing RETURN action's built-in restock moves out of `OrderService`: the `RETURNED`
  transition no longer calls `restockReturn` itself.
- **`POST /orders/{id}/return`**: kept for the current frontend (permission `ORDER_CLOSE`, as
  today); becomes a wrapper that calls `ReturnService.createAndReceive(...)` in one transaction:
  all remaining units, `restock: true` → restockable, `restock: false` → damaged, reason `OTHER`
  with the request's `reason` text as `notes`. Result: one `RECEIVED` return. Bulk `RETURN`
  stays refused.
- Order response gets `items[].returnableQuantity`, so the order page can show "1 of 3 returned"
  and hide "Create return" when nothing is left. The list of returns comes from
  `GET /orders/{id}/returns`.
- Old one-step `/return` on an order that is already `RETURNED` (for example a courier return
  still `EXPECTED`) answers `200` and changes nothing: receive that return instead.

### Customer counters

| Event | Call | Effect |
|-------|------|--------|
| RTO return created (order `SHIPPED → RETURNED`) | `recordReturned(customerId)` (existing) | `returnedOrders +1` |
| After-delivery return created, first return of that order | `recordReturnAfterDelivery(customerId)` (new) | `stats.returnedAfterDeliveryOrders +1` (new field, `Int32`, default `0`) |
| Later returns of the same order | none | counted once per order |

`returnedOrders` stays RTO-only (orders that never reached the customer). `totalSpent` is not
changed: refunds are not tracked in this module. "First return of this order" = the order's
`returnableQuantity` sum was still equal to its `quantity` sum before this claim (known inside
the same transaction). All counter calls run in the return's transaction, like Order
(`ORDER.md` §1).

---

## 6. Endpoints

Base `/api/v1`. Shop always from the JWT; a `shopId` in a body is ignored.

Permissions (new, `SECURITY.md` §3):

| Permission | Meaning | Default roles |
|------------|---------|---------------|
| `RETURN_VIEW` | See returns | `SHOP_OWNER`, `MODERATOR`, `PACKER`, `ACCOUNTANT` |
| `RETURN_MANAGE` | Create, receive, edit, close returns | `SHOP_OWNER`, `MODERATOR`, `PACKER` |

| Method | Path | Permission | Request → Response |
|--------|------|------------|--------------------|
| GET | `/returns` | `RETURN_VIEW` | `?status=&reason=&kind=&source=&from=&to=&q=&page=&size=` → page of `ReturnSummary`, newest first |
| GET | `/returns/{id}` | `RETURN_VIEW` | → `ReturnResponse` |
| GET | `/orders/{id}/returns` | `RETURN_VIEW` + `ORDER_VIEW` | → `[ReturnSummary]`, newest first; other shop's order → `404` |
| POST | `/orders/{id}/returns` | `RETURN_MANAGE` | `CreateReturnRequest` → `201 ReturnResponse` (`EXPECTED`); repeat `requestId` → `200` |
| POST | `/returns/{id}/receive` | `RETURN_MANAGE` | `ReceiveReturnRequest` → `ReturnResponse` (`RECEIVED`) |
| POST | `/returns/{id}/close` | `RETURN_MANAGE` | `{returnShippingLoss?, notes?}` → `ReturnResponse` (`CLOSED`). Loss must be set (here or before). From `EXPECTED`, `notes` is required |
| PATCH | `/returns/{id}` | `RETURN_MANAGE` | `{reason?, notes?, returnShippingLoss?, version}` → `ReturnResponse`. Not when `CLOSED` |

```
CreateReturnRequest  {requestId (UUID), reason, items: [{variantId, quantity (1–999)}] (1–50, unique),
                      notes? (≤1000, required for OTHER), returnShippingLoss? (0–500000)}
ReceiveReturnRequest {items: [{variantId, restockable (≥0), damaged (≥0)}]  // every return item exactly once
                      notes?, returnShippingLoss?}
ReturnResponse       {id, orderId, orderNumber, customer{id, name, phone}, shipmentId, kind, source,
                      status, reason, items[{productId, variantId, sku, productName, variantName, unitPrice,
                      expectedQuantity, restockableQuantity, damagedQuantity, missingQuantity}],
                      returnShippingLoss, damagedValue (Σ damaged × unitPrice), notes,
                      allowedActions [RECEIVE, CLOSE, EDIT], createdBy{id,name}, receivedBy?, receivedAt?,
                      closedBy?, closedAt?, version, createdAt, updatedAt}
ReturnSummary        {id, orderId, orderNumber, customerName, customerPhone, kind, source, status, reason,
                      units (Σ expected), returnShippingLoss, createdAt, receivedAt}
```

- **Receive body**: every return item listed exactly once (a missing one → `400`), so staff
  must look at each item. `restockable + damaged > expected` → `400` on that line.
- **List filters**: `status` multi, `reason` / `kind` / `source` one value, `from` / `to` Asia/Dhaka
  days on `createdAt` (inclusive, like orders), `q` = order number (`SD-1042`, `#1042`, `1042`)
  or customer phone (normalized). `page` 0-based, `size` default 20, max 100.
- Another shop's id in a list filter → empty page; on a `{id}` endpoint → `404`.

### Errors

| Situation | Status | `code` |
|-----------|--------|--------|
| Bean Validation (sizes, missing reason, OTHER without notes, bad UUID, duplicate variant, receive line missing / over expected, bad query values) | 400 | `VALIDATION_FAILED` |
| Decimal number, unknown enum, broken JSON | 400 | `MALFORMED_REQUEST` |
| Return / order unknown **or of another shop**; variant not in the order | 404 | `NOT_FOUND` |
| Order not `DELIVERED` / `SHIPPED` (manual create) | 409 | `ORDER_NOT_RETURNABLE` |
| Manual create for a `SHIPPED` order with an active courier shipment | 409 | `SHIPMENT_ACTIVE` |
| Close from `EXPECTED` without `notes` | 400 | `VALIDATION_FAILED` (`notes`) |
| More units than ordered minus already returned | 409 | `RETURN_QUANTITY_EXCEEDED` (`fieldErrors`) |
| Wrong status for receive / close / edit | 409 | `INVALID_RETURN_STATUS` |
| Close without `returnShippingLoss` | 409 | `RETURN_LOSS_REQUIRED` |
| Stale `version` on PATCH | 409 | `CONCURRENT_MODIFICATION` |
| Same `requestId`, different body | 409 | `REQUEST_ID_REUSED` |
| Restock above 1,000,000 | 409 | `STOCK_LIMIT_EXCEEDED` |
| Missing permission | 403 | `FORBIDDEN` |

---

## 7. Rules

- **Multi-tenancy**: `shopId` only from `CurrentUser.shopId()`, or in the listener / sweep from
  our own shipment via `SystemActorScope`. Every query starts with `shopId`. Another shop's
  return, order or variant → `404`, never `403`.
- **Never more back than sold**: Σ `expectedQuantity` of all returns of an order ≤ item
  `quantity`, guaranteed by the conditional `$inc` on `returnableQuantity`.
- **Restock exactly once** per return, at `RECEIVED`, guarded by `{status: EXPECTED}`.
- **No delete.** A wrong return is closed with a note (`EXPECTED → CLOSED`).
- **Targeted updates only** (`$set` / `$inc` with `{_id, shopId, status}` or `version`), never a
  full-document save after insert.
- **Money and quantities are integers**; `2.5` → `400 MALFORMED_REQUEST`.

---

## 8. Backend structure

```
com.sellerdesk.returns
├── controller  ReturnController (/returns, /orders/{id}/returns)
├── service     ReturnService (create manual, createFromShipment, createAndReceive, receive, close,
│               edit, lists), ReturnStatusMachine, ReturnCreationListener, ReturnCreationSweeper,
│               ReturnMapper, ReturnErrors
├── repository  ReturnRepository (shopId methods + insert),
│               ReturnQueryRepository (MongoTemplate: filters, conditional status updates)
├── dto         CreateReturnRequest, ReceiveReturnRequest, CloseReturnRequest, UpdateReturnRequest,
│               ReturnResponse, ReturnSummary
└── model       ReturnRecord (collection `returns`; "Return" alone reads like the keyword), ReturnItem,
                ReturnStatus, ReturnReason, ReturnKind, ReturnSource
```

Dependencies: `returns → order`, `returns → inventory`, `returns → customer`, `returns → courier`
(event + routing read), `returns → common`. Nothing points back: `order` calls `ReturnService`
for the old `/return` endpoint through an interface defined in `order` (`ReturnHandler`,
implemented by `returns`, like `ShipmentGuard`).

### Changes in existing code (when built)

1. `OrderItem.returnableQuantity` + migration; set on create / PENDING edit.
2. `OrderService`: `forReturn`, `applyReturnCreated`; RETURN transition no longer restocks; old
   `/return` delegates to `ReturnHandler`.
3. `CustomerService.recordReturnAfterDelivery` + `stats.returnedAfterDeliveryOrders` (also in
   `CustomerResponse.stats`).
4. `InventoryService.restockReturn(lines, orderRef, returnId)`; `StockMovement.returnId`;
   `?returnId=` filter on `/inventory/movements`.
5. `courier`: publish `ShipmentReturnedEvent`; `ShipmentRoutingRepository.findReturnedSince`;
   a read method for "latest shipment of an order" (for manual `SHIPPED` returns).
6. `TransactionRunner.runNew(...)` (`REQUIRES_NEW`).
7. `Permission`: `RETURN_VIEW`, `RETURN_MANAGE` + default role matrix (§6). Staff permissions
   are stored per user (`STAFF.md` §2), so a startup migration adds them to existing staff whose
   role default includes them.
8. ArchUnit: `returns` allowed dependencies.
9. Docs: `SCOPE.md`, `ARCHITECTURE.md`, `SCHEMA.md`, `API.md`, `SECURITY.md`, `ORDER.md` §4/§8,
   `COURIER.md` §5 (`RETURNED` now creates a return), `CLAUDE.md` (feature list + tenant module list).
10. Frontend (separate task): `/returns` list with tabs, return detail with per-item receive form,
   "Create return" on delivered orders, returns panel on the order page.

---

## 9. Tests

**Unit** (`ReturnServiceTest`, `ReturnStatusMachineTest`):
- status machine over all 3 × 3 pairs (+ create): allowed, same status (no-op), illegal → 409;
- create: `kind` from order status; `SHIPPED` order → order `RETURNED` + `recordReturned`;
  `DELIVERED` → order unchanged, after-delivery counter only on the first return;
- receive: only `restockable > 0` lines go to `restockReturn`; all damaged → no call;
  `missing` computed; line over expected / missing line → 400;
- close: loss required; `CLOSED` cannot be edited;
- repositories always called with the `TenantContext` shop.

**Integration** (`ReturnIntegrationTest extends MongoIntegrationTestBase`):
- **RTO full flow**: ship (stock `{5,0,5}` → `{3,0,3}`), shipment `RETURNED` webhook → return
  `EXPECTED`, order `RETURNED`, `returnedOrders 1`, stock unchanged; receive 1 restockable +
  1 damaged → stock `{4,0,4}`, one `RETURN` movement of 1; close → `CLOSED`.
- **Double receive**: receive twice in a row → second `200`, same body, one movement;
  **10 parallel receives** (`CountDownLatch`) → exactly one `RETURN` movement per line, `onHand`
  up once, all callers `200`.
- **Over-return**: order qty 3; return 2 → ok; return 2 more → `409 RETURN_QUANTITY_EXCEEDED`,
  nothing written; **two parallel returns of 2** → exactly one succeeds; `returnableQuantity 1`.
- **Partial return**: order with 3 variants, return 1 unit of variant B only → only B claimed and
  restocked; a second return of variant C later works; order stays `DELIVERED`.
- variant not in the order → `404`; `PENDING` / `CONFIRMED` / `PACKED` / `CANCELLED` / `RETURNED`
  → `409 ORDER_NOT_RETURNABLE`; no time limit (order delivered 200 days ago → ok).
- **Manual `SHIPPED` return**: no shipment → order `RETURNED`, `returnedOrders +1`; active
  shipment → `409 SHIPMENT_ACTIVE`; shipment `RETURNED` but event not yet processed → return gets
  the `shipmentId`, the later event / sweep creates nothing.
- **Close early**: `EXPECTED → CLOSED` without notes → `400`; with notes → `CLOSED`, no movement,
  `returnableQuantity` unchanged (a new return for those units → `409`).
- **Missing units**: expected 3, receive 1 restockable + 1 damaged → `missingQuantity 1`, one
  `RETURN` movement of 1.
- `RETURN` movements carry `returnId`; `/inventory/movements?returnId=` lists them.
- After-delivery counter: two returns of one order → `returnedAfterDeliveryOrders 1`.
- Loss: auto return takes `courierFee`; close with no loss → `409 RETURN_LOSS_REQUIRED`.
- **Event idempotency**: the same `RETURNED` webhook twice, and event + sweep in parallel →
  exactly one return (unique index #4).
- **Listener failure**: forced failure in `createFromShipment` (`collMod` validator on
  `returns`) → webhook still `200`, shipment `RETURNED`; after removing the validator the sweep
  creates the return.
- **Old endpoint**: `POST /orders/{id}/return` with mixed `restock` → one `RECEIVED` return, same
  stock result as Phase 1; a second auto event for that order → no second return / restock.
- `requestId` repeat → same return; different body → `REQUEST_ID_REUSED`.
- receive with restock above 1,000,000 → `409`, return still `EXPECTED`, nothing restocked.
- list filters (status multi, reason, kind, source, Dhaka dates, `q` number / phone), paging,
  `explain` uses `shopId` indexes.

**Controller** (`ReturnControllerTest`): each endpoint `403` without its permission;
`PLATFORM_ADMIN` → `403`; no token → `401`; validation `400`s.

**`TenantIsolationTest` → `@Nested class Returns`** (`assertHiddenFromOtherShop`):
- A with B's return id → `404` on `GET /returns/{id}`, `PATCH`, `receive`, `close`; B's return,
  stock and movements unchanged.
- A creates a return for B's order (`POST /orders/{B}/returns`) → `404`; `GET /orders/{B}/returns`
  → `404`; nothing claimed on B's order.
- A's return with B's `variantId` (on A's order) → `404`.
- `GET /returns` shows only A's returns, also with `q` = B's order number / phone.
- `"shopId": "<B>"` in create / receive / close / patch bodies → ignored.
- B's shipment `RETURNED` (body with A's `shopId` / `orderId`) → return created only in B, with
  `TenantContext = B`; A untouched. Sweep creates B's missing return inside B only.
- A `requestId` already used by B does not block A.

A module is done only when these pass (CLAUDE.md).

---

## 10. Out of scope

Refund payments (bKash / cash back to the customer), exchanges (new order for a replacement),
return shipping booked through our courier integration, customer risk score, return reports /
analytics, return labels.

---

## 11. Resolved questions

Decided on 2026-11-29 (all recommended defaults):

1. **RTO order status**: the order becomes `RETURNED` when the return is created; stock is
   restocked later, at `RECEIVED` (§1, §5).
2. **Old `POST /orders/{id}/return`**: kept as a wrapper that creates and receives a return in
   one step; one restock path (§5).
3. **Units missing from the parcel**: recorded as `missingQuantity`, not restocked, stay claimed (§2).
4. **Close without receive**: `EXPECTED → CLOSED` allowed with a required note; no restock,
   units stay claimed (§3).
5. **`returnShippingLoss` default**: the shipment's `courierFee` when known, else empty;
   required before `CLOSED` (§1).
6. **Auto-create**: after-commit `ShipmentReturnedEvent`, new transaction, unique index on
   `{shopId, shipmentId}`, hourly sweep for missed events (§4).
7. **Customer counters**: new `stats.returnedAfterDeliveryOrders`, counted once per order;
   `returnedOrders` stays RTO-only; `totalSpent` unchanged (§5).
8. **Reason of auto returns**: `CUSTOMER_REFUSED`, editable with `PATCH` until `CLOSED` (§4).
9. **Manual return of a `SHIPPED` order**: allowed (`kind = RTO`); refused while a courier
   shipment is active; linked to a `RETURNED` shipment when there is one (§4).
10. **`returnId` on `stock_movements`**: added, with a `?returnId=` filter (§5).
11. **Permissions**: new `RETURN_VIEW` (owner, moderator, packer, accountant) and
    `RETURN_MANAGE` (owner, moderator, packer); closing needs no extra permission (§6).
12. **Return window**: none (§1).
13. **Frontend**: separate task after the backend is built and tested.

No open questions remain.
