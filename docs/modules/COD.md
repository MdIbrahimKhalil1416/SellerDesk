# COD reconciliation module — Design (Phase 2)

Matches what the courier owes the seller against what the courier actually paid. Couriers collect
cash on delivery (COD) from customers, keep their charges, and pay the rest to the seller in
batches ("payouts", usually weekly). Sellers today check these payouts by hand against a printed
list and often never notice a missing ৳500. This module:

1. computes, per finished shipment, what the courier should pay (**expected payout**);
2. lets an accountant group finished shipments into a **settlement** (one courier payout);
3. records what was really received, shows the difference, and lets them mark a dispute;
4. shows how much COD is still **outstanding** per courier.

Status: **backend and frontend built** (2026-11-29). Frontend `features/cod` (`/cod`, `/cod/settlements`,
`/cod/settlements/:id`). Backend package `com.sellerdesk.cod`, plus
`courier.service.CodShipments` / `CodPayout` and `courier.provider.mock.MockFees`. Built as designed, with
these small additions (also reflected below):
- a settlement must add up to a positive amount (`409 SETTLEMENT_NOT_POSITIVE`): a returns-only
  "payout" would mean the seller owes the courier, which is settled in the next payout instead;
- payments are accepted while `PENDING`, `PARTIAL` or `DISPUTED` (a `SETTLED` or `VOID` settlement
  answers `409 SETTLEMENT_CLOSED`); amounts `1`–`1,000,000,000` poisha;
- `receivedAt` is the latest payment's `receivedAt`; `itemCount` is stored for the list;
- tests send mock webhooks with or without fee fields instead of a `nextFees` switch;
- `ShipmentResponse` keeps `courierFee` (delivery charge, or return fee when returned) for older clients.
Backend package `com.sellerdesk.cod`, frontend `features/cod`.

Related: `COURIER.md` §3 (shipments, `collectedAmount`, `codMismatch`, `courierFee`), §5 (webhook),
§6 (partial delivery); `RETURNS.md` §1 (return shipping loss defaults to the courier fee);
`ORDER.md` §2 (`codAmount`); `SECURITY.md` §3–5; `SCHEMA.md` §9a, §10–11; `SCOPE.md` (COD
reconciliation is listed as Phase 2: move it into scope when this is built).

---

## 1. Decisions (and why)

Decided 2026-11-29 (§10).

| Decision | Why |
|----------|-----|
| **All money is `long` poisha; integer arithmetic only.** No `double`, no `BigDecimal` in the model. Percent fees are computed by the provider adapter, never by this module. | Same rule as everywhere (`SCHEMA.md` §2). Sums of poisha are exact; a settlement of 300 parcels must add up to the last poisha. |
| **Expected payout is computed once per shipment, when it is finished**, from the fees the courier reported, and stored on the shipment (`expectedPayout`). | The courier's fees are facts at that moment. Storing the result means the list, the settlement and the summary all show the same number, and nothing re-derives it later with different rules. |
| **Delivered**: `expectedPayout = collectedAmount − courierCharge − codFee`. **Returned**: `expectedPayout = −returnFee` (a deduction; the delivery charge is not billed again). | Matches how couriers pay: they keep their charges from the cash they collected; a returned parcel brings in no cash but still costs a fee, which they subtract from the next payout. |
| **Three new fee fields on `Shipment`: `courierCharge`, `codFee`, `returnFee`** (poisha), replacing the single `courierFee`. The adapter maps each provider's fee names to these. Fees the courier did not report can be entered by hand until the shipment is in a settlement. | One "fee" cannot tell delivery charge, COD commission and return charge apart, and couriers bill them separately. The payout formula needs all three. Real couriers do not always send fees in webhooks; the payout statement has them. |
| **Settlement = one courier payout**, a separate document that **snapshots** each included shipment's amounts. | The payout statement from the courier is one event with one bank/bKash transfer. A snapshot keeps the settlement exact even if a shipment record changes later (late webhook). |
| **A shipment belongs to at most one settlement**, enforced by a conditional update on the shipment (`settlementState: OPEN → IN_SETTLEMENT`) inside the settlement's transaction. | Double counting a shipment would make the seller think the courier paid less than it did (or hide a real shortfall). A check-then-insert has a race gap; the conditional update does not (same trick as stock). |
| **Once a shipment is in a settlement, its money fields are locked.** A later courier event may still change status/events, but never `collectedAmount` or the fees; the attempt is recorded as an event note. | The settlement was agreed on those numbers. Changing them behind it would make the books disagree with the payout. |
| **`receivedAmount` is the sum of recorded payments; `difference = receivedAmount − expectedAmount` is always recomputed by the server.** The client never sends `difference` or `status`. | Same rule as order totals: the server is the only source of derived money. |
| **Status is derived from the amounts, except `DISPUTED` and `VOID`**: no payment → `PENDING`; `0 < received < expected` → `PARTIAL`; `received ≥ expected` → `SETTLED` (an overpayment shows as a positive difference); `DISPUTED` is set by a person with a reason and can be resolved; `VOID` undoes a settlement made by mistake (only without payments). | The accountant should never have to choose "partial" or "settled" by hand; the numbers decide. A dispute is a human judgement ("courier says 3 parcels were returned, we say delivered") and must be closable once sorted out. |
| **The `cod` module never writes `shipments` directly**; it calls a `courier` method (`claimForSettlement`, `MANDATORY`) inside its transaction. | `ARCHITECTURE.md` §1: one owner per collection (`courier` owns `shipments`). |
| **Separate permissions `COD_VIEW` / `COD_MANAGE`**, both in the `SHOP_OWNER` and `ACCOUNTANT` defaults; `MODERATOR` and `PACKER` get neither. | Money reconciliation is the accountant's job; moderators and packers should not see payout totals. |
| **Only finished courier shipments take part** (`DELIVERED`, `RETURNED`), at most 500 per settlement. Orders shipped by hand (no shipment) are out of scope. | Without a shipment there is no courier record of collection or fees to reconcile against. |

---

## 2. Money model

### Per shipment (stored on `shipments`, owner `courier`)

New fields (all poisha, `Int64`):

| Field | Set when | Meaning |
|-------|----------|---------|
| `courierCharge` | `DELIVERED` | delivery charge the courier keeps |
| `codFee` | `DELIVERED` | the courier's commission on the cash collected (often ~1 %) |
| `returnFee` | `RETURNED` | the charge for bringing the parcel back |
| `expectedPayout` | `DELIVERED` / `RETURNED`, once all needed fees are known | signed: what this shipment adds to (or takes from) the next payout |
| `finishedAt` | `DELIVERED` / `RETURNED` | when the courier reported the final status; drives the period and lists |
| `settlementState` | `OPEN` when finished with `expectedPayout`; `IN_SETTLEMENT` when claimed | `OPEN` exists for a partial index; missing = not ready for settlement |
| `settlementId` | when claimed | → `cod_settlements._id` |

`courierFee` (existing) is **replaced**: the mock fills the new fields; documents written before
this module read `courierFee` as `courierCharge` (delivered) or `returnFee` (returned) once, when
the module first touches them. `RETURNS.md`'s default `returnShippingLoss` switches from
`courierFee` to `returnFee`.

**Formulas** (integer, no rounding inside this module):

```
DELIVERED: expectedPayout = collectedAmount − courierCharge − codFee
RETURNED : expectedPayout = − returnFee
```

- `collectedAmount` missing on a delivered shipment → treat as `codAmount` (the courier said
  "delivered" without an amount).
- Any needed fee missing → `expectedPayout` stays unset and the shipment is **not ready**
  (`settlementState` unset). It shows in the "missing fees" list with a manual fee entry
  (`PATCH /cod/shipments/{id}/fees`, §5).
- `expectedPayout` may be negative (returned, or a tiny COD with high charges).
- `codMismatch` (`collectedAmount ≠ codAmount`, `COURIER.md` §6) is shown next to the shipment
  but does not change the formula: the payout is based on what the courier says it collected.

### What the courier adapter reports

`CourierUpdate` gets `courierCharge`, `codFee`, `returnFee` (all `Long`, poisha, nullable) in
place of `courierFee`. Each adapter converts its provider's units and rounding; this module only
adds and subtracts integers.

### Mock provider

Deterministic, so tests can predict every number:

| Fee | Mock rule |
|-----|-----------|
| `courierCharge` | ৳60 (`6000`) if the recipient zone is `INSIDE_DHAKA`, else ৳120 (`12000`) |
| `codFee` | 1 % of `collectedAmount`, rounded half up in integers: `(collected + 50) / 100` |
| `returnFee` | equal to the delivery charge of that zone (৳60 / ৳120) |

- Sent on the `delivered` webhook / track result (`courierCharge`, `codFee`, `collectedAmount`)
  and on `returned` (`returnFee`).
- Tests send the `delivered` / `returned` webhook with or without these fields ("no fees reported").
- Example: COD ৳1,250 inside Dhaka → collected `125000`, charge `6000`, COD fee `1250`,
  expected payout `117750` (৳1,177.50).

### Per settlement

```
expectedAmount = Σ items[].expectedPayout          (snapshot at creation)
receivedAmount = Σ payments[].amount
difference     = receivedAmount − expectedAmount   (negative = the courier paid less)
```

---

## 3. Data: `cod_settlements` (tenant-owned, owner `cod`)

| Field | Type | Req | Notes |
|-------|------|-----|-------|
| `_id` | ObjectId | Y | |
| `shopId` | ObjectId | Y | from the JWT |
| `number` | Int64 | Y | per-shop sequence (`shops.settlementSeq`, taken like order numbers), shown as `STL-12` |
| `provider` | String | Y | `CourierCode`; every item has this provider |
| `periodFrom`, `periodTo` | Date | Y | Dhaka days, inclusive; default = min / max `finishedAt` of the items; editable label only |
| `providerReference` | String | N | ≤ 100, the courier's payout id / statement number |
| `items` | Array\<SettlementItem\> | Y | 1–500; moved to `voidedItems` on void |
| `voidedItems` | Array\<SettlementItem\> | N | `VOID` only: the items it held, for history |
| `expectedAmount` | Int64 | Y | Σ `items.expectedPayout`, server-computed |
| `payments` | Array\<Payment\> | Y | newest last, max 20 |
| `receivedAmount` | Int64 | Y | Σ `payments.amount`, server-computed (`0` at create) |
| `difference` | Int64 | Y | `receivedAmount − expectedAmount`, server-computed |
| `status` | String | Y | `PENDING`, `PARTIAL`, `SETTLED`, `DISPUTED`, `VOID` |
| `disputeReason` | String | N | 1–500, required for `DISPUTED` |
| `voidReason` | String | N | 1–500, required for `VOID` |
| `notes` | String | N | ≤ 1000 |
| `receivedAt` | Date | N | latest `receivedAt` of the payments |
| `itemCount` | Int32 | Y | `items.size()` at creation, so the list needs no items |
| `requestId` | String | N | client UUID of the create (idempotency) |
| `createdBy`, `createdByName` | ObjectId, String | Y | |
| `version` | Int64 | Y | `@Version` |
| `createdAt`, `updatedAt` | Date | Y | |

**`SettlementItem`** (snapshot from the shipment): `shipmentId`, `orderId`, `orderNumber`,
`trackingCode`, `outcome` (`DELIVERED` / `RETURNED`), `codAmount`, `collectedAmount`,
`courierCharge`, `codFee`, `returnFee`, `expectedPayout`, `finishedAt`.

**`Payment`**: `amount` (Int64, `1`–`100,000,000,000`), `receivedAt` (Date, given by the user,
not in the future), `method` (`BANK`, `BKASH`, `NAGAD`, `CASH`, `OTHER`), `reference` (≤ 100),
`requestId` (UUID, idempotency), `recordedBy`, `recordedByName`, `recordedAt`.

### Indexes

`cod_settlements` (all start with `shopId`):

1. `{shopId: 1, number: 1}` **unique**.
2. `{shopId: 1, status: 1, createdAt: -1, _id: -1}`: list by status.
3. `{shopId: 1, provider: 1, createdAt: -1, _id: -1}`: list by courier; outstanding summary.
4. `{shopId: 1, "items.shipmentId": 1}` **unique**, partial (`items.shipmentId` exists): the last
   line of defence against a shipment in two settlements (a multikey unique index: no two
   documents may share an item's `shipmentId`). The partial filter keeps void settlements (whose
   `items` are moved to `voidedItems`) out of it, so their shipments can be settled again and two
   void settlements never collide on an empty array.
5. `{shopId: 1, requestId: 1}` **unique**, partial (`requestId` exists).

`shipments` (new):

6. `{shopId: 1, provider: 1, settlementState: 1, finishedAt: -1}` partial
   `{settlementState: "OPEN"}`: the unsettled list and the outstanding summary.

---

## 4. Lifecycle

```
create (from OPEN shipments)
        │
        ▼
     PENDING ──payment──► PARTIAL ──payment (sum = expected)──► SETTLED
        │                    │
        └──── dispute ───────┴──────────────► DISPUTED ──resolve──► (status from amounts)
     PENDING (no payments) ──void──► VOID   (shipments back to OPEN)
```

- **Create**: one transaction. Insert the settlement, then
  `courierShipments.claimForSettlement(settlementId, shipmentIds)` = one `updateMany`
  `{shopId, _id: {$in: ids}, provider, settlementState: "OPEN"} → {settlementState: "IN_SETTLEMENT", settlementId}`.
  `modifiedCount < ids.size` → throw `409 SHIPMENT_ALREADY_SETTLED` (the transaction rolls back
  the insert); the response names the shipments that were not `OPEN`. A parallel create with an
  overlapping shipment conflicts on the shipment documents and is retried; it then finds them
  `IN_SETTLEMENT`. Unique index #4 is the last guard.
- **Payment**: conditional update `{_id, shopId, version}`: `$push` the payment, `$set`
  `receivedAmount`, `difference`, `status`, `receivedAt` computed from the stored payments + this
  one. Same payment `requestId` again → `200`, nothing added.
- **Overpayment** (`received > expected`) → status `SETTLED` with a positive `difference`.
- **Dispute**: `PENDING` / `PARTIAL` / `SETTLED` → `DISPUTED` with `disputeReason`. Payments can
  still be recorded while disputed (the status stays `DISPUTED`). Leaving it
  (`POST .../resolve`) puts the status back to what the amounts say.
- **Void**: a `PENDING` settlement with no payments → `VOID` with a reason, in one transaction
  with `courierShipments.releaseFromSettlement(settlementId)` (shipments back to `OPEN`, the
  settlement id removed). The settlement stays as history, its `items` moved to `voidedItems` (so unique
  index #4 no longer holds them). Single items cannot be removed: void and create a new one.
- `SETTLED` with `difference = 0` is final for payments (a further payment → `409
  SETTLEMENT_CLOSED`); disputing it is still allowed.

---

## 5. Endpoints

Base `/api/v1`. Shop always from the JWT; a `shopId` in a body is ignored. Money in poisha.

| Method | Path | Permission | Request → Response |
|--------|------|------------|--------------------|
| GET | `/cod/shipments/unsettled` | `COD_VIEW` | `?provider=&outcome=DELIVERED\|RETURNED&from=&to=&page=&size=` → page of `UnsettledShipment {shipmentId, orderId, orderNumber, trackingCode, provider, outcome, codAmount, collectedAmount, codMismatch, courierCharge, codFee, returnFee, expectedPayout, finishedAt}`, oldest first (index #6) |
| GET | `/cod/shipments/missing-fees` | `COD_VIEW` | finished shipments without `expectedPayout`, same row shape |
| PATCH | `/cod/shipments/{id}/fees` | `COD_MANAGE` | `{courierCharge?, codFee?, returnFee?, collectedAmount?}` → `UnsettledShipment`. Only while not in a settlement (`409 SHIPMENT_LOCKED`); recomputes `expectedPayout`, sets `OPEN`. Each value `0`–`100,000,000`; the manual entry is stored as an event ("fees entered by …") |
| POST | `/cod/settlements` | `COD_MANAGE` | `{requestId, provider, shipmentIds (1–500, unique), providerReference?, periodFrom?, periodTo?, notes?}` → `201 SettlementResponse` (`PENDING`) |
| GET | `/cod/settlements` | `COD_VIEW` | `?status=&provider=&from=&to=&page=&size=` → page of `SettlementSummary {id, number, provider, periodFrom, periodTo, itemCount, expectedAmount, receivedAmount, difference, status, createdAt}` |
| GET | `/cod/settlements/{id}` | `COD_VIEW` | → `SettlementResponse` |
| POST | `/cod/settlements/{id}/payments` | `COD_MANAGE` | `{requestId, amount, receivedAt, method, reference?}` → `SettlementResponse` |
| POST | `/cod/settlements/{id}/dispute` | `COD_MANAGE` | `{reason}` → `SettlementResponse` (`DISPUTED`) |
| POST | `/cod/settlements/{id}/resolve` | `COD_MANAGE` | `{note?}` → `SettlementResponse` (status from amounts) |
| POST | `/cod/settlements/{id}/void` | `COD_MANAGE` | `{reason}` → `SettlementResponse` (`VOID`). Only `PENDING` without payments |
| GET | `/cod/summary` | `COD_VIEW` | → `[OutstandingSummary {provider, unsettledCount, unsettledExpected, openSettlementCount, openSettlementShortfall, outstanding}]` |

```
SettlementResponse {id, number ("STL-12"), provider, periodFrom, periodTo, providerReference,
                    items[{shipmentId, orderId, orderNumber, trackingCode, outcome, codAmount,
                           collectedAmount, courierCharge, codFee, returnFee, expectedPayout, finishedAt}],
                    expectedAmount, receivedAmount, difference, status, disputeReason, notes,
                    payments[{amount, receivedAt, method, reference, recordedBy{id, name}, recordedAt}],
                    allowedActions [RECORD_PAYMENT, DISPUTE, RESOLVE, VOID],
                    createdBy{id, name}, receivedAt, version, createdAt, updatedAt}
```

**Outstanding summary** per provider:
`unsettledExpected = Σ expectedPayout of OPEN shipments`;
`openSettlementShortfall = Σ (expectedAmount − receivedAmount)` of settlements not `SETTLED`
(`PENDING`, `PARTIAL`, `DISPUTED`; `VOID` never counts);
`outstanding = unsettledExpected + openSettlementShortfall`. One aggregation per collection, both
starting with `$match {shopId}` (indexes #3 and #6).

### Errors

| Situation | Status | `code` |
|-----------|--------|--------|
| Bean Validation (sizes, duplicate ids, `amount < 1`, `receivedAt` in the future, missing reason) | 400 | `VALIDATION_FAILED` |
| Decimal money, unknown enum, broken JSON | 400 | `MALFORMED_REQUEST` |
| Settlement or shipment unknown **or of another shop** (also a `shipmentIds` entry of another shop) | 404 | `NOT_FOUND` (`fieldErrors[shipmentIds[i]]`) |
| Shipment not `OPEN` (in another settlement, missing fees, not finished, other provider) | 409 | `SHIPMENT_NOT_SETTLEABLE` (`fieldErrors` per id) |
| Shipment claimed by a parallel settlement | 409 | `SHIPMENT_ALREADY_SETTLED` |
| Payment on a settled (difference 0) settlement; fees edit on a shipment in a settlement | 409 | `SETTLEMENT_CLOSED` / `SHIPMENT_LOCKED` |
| Wrong status for dispute / resolve / void | 409 | `INVALID_SETTLEMENT_STATUS` |
| Stale `version` | 409 | `CONCURRENT_MODIFICATION` |
| Same `requestId`, different body | 409 | `REQUEST_ID_REUSED` |
| Missing permission | 403 | `FORBIDDEN` |

---

## 6. Rules

- **Integers only.** Every amount is `long` poisha; JSON `2.5` → `400 MALFORMED_REQUEST`. Sums
  use `Math.addExact` (500 items × ৳10 lakh cannot overflow, but the check costs nothing).
- **Derived values are never accepted from the client**: `expectedPayout`, `expectedAmount`,
  `receivedAmount`, `difference`, `status`. Unknown fields are ignored.
- **One settlement per shipment**: conditional claim + unique multikey index.
- **Locked after inclusion**: `courier` refuses to change `collectedAmount` / fees of a shipment
  with `settlementId`; the event is stored with a note ("money fields locked by settlement
  STL-12"). Fees edit → `409 SHIPMENT_LOCKED`.
- **Multi-tenancy**: `shopId` only from `CurrentUser.shopId()`. Every query starts with
  `shopId`. Another shop's settlement or shipment id → `404`, never `403`. A create with one
  foreign shipment id fails as a whole (nothing claimed).
- **One provider per settlement**: all items must have the settlement's `provider`.
- **No delete.** Settlements are voided or disputed, never removed.

---

## 7. Backend structure

```
com.sellerdesk.cod
├── controller  CodShipmentController (/cod/shipments), SettlementController (/cod/settlements, /cod/summary)
├── service     SettlementService (create, payment, dispute, resolve, void, reads),
│               SettlementMath (pure functions: expected, received, difference, status),
│               OutstandingService, SettlementMapper, CodErrors
├── repository  SettlementRepository (shopId methods + insert), SettlementQueryRepository
│               (conditional updates, lists, summary aggregation)
├── dto         requests / responses above
└── model       Settlement, SettlementItem, Payment, SettlementStatus, PaymentMethod
```

Dependencies: `cod → courier` (`CodShipments`: reads, `claimForSettlement`, `releaseFromSettlement`,
`setFees`), `cod → shop` (settlement number), `cod → auth` (user names), `cod → common`.

### Changes in existing code (when built)

1. `Shipment`: `courierCharge`, `codFee`, `returnFee`, `expectedPayout`, `finishedAt`,
   `settlementState`, `settlementId`; index #6; `courierFee` read as fallback (§2).
2. `CourierUpdate` / `WebhookEvent`: three fee fields; `ShipmentEventApplier` computes
   `expectedPayout` and `settlementState` on `DELIVERED` / `RETURNED`, and locks money fields when
   `settlementId` is set.
3. Mock provider and simulator: fee rules (§2, `MockFees`).
4. `courier.service.CodShipments` (public API for `cod`, `MANDATORY` writes).
5. `ShipmentReads.ShipmentFacts`: `returnFee` instead of `courierFee` (Returns default loss).
6. `ShopService.nextSettlementNumber()` (`$inc shops.settlementSeq`), like order numbers.
7. `Permission`: `COD_VIEW`, `COD_MANAGE`; role defaults; one-time migration like
   `ReturnPermissionsMigration`.
8. Docs: `SCOPE.md`, `SCHEMA.md` (`cod_settlements`, shipment fields), `API.md`, `SECURITY.md`,
   `COURIER.md` §3/§5, `RETURNS.md` §1, `CLAUDE.md` (feature + tenant module lists).
9. Frontend (separate task): `/cod` with outstanding cards per courier, unsettled list with
   checkboxes → "Create settlement", settlement list and detail with "Record payment", "Dispute".

---

## 8. Tests

**Unit** (`SettlementMathTest`, `SettlementServiceTest`, mock fee rules):
- delivered: `collected − charge − codFee`; returned: `−returnFee`; negative totals; missing
  collected → `codAmount`; missing fee → not ready;
- mock fees: inside / outside Dhaka charge; COD fee rounding (`125000 → 1250`, `125049 → 1250`,
  `125050 → 1251`); return fee;
- status from amounts: `0 → PENDING`, `< → PARTIAL`, `= → SETTLED`, `> → SETTLED` with positive
  difference; `DISPUTED` stays until resolved; resolve → status from amounts;
- difference always `received − expected`, never taken from the client;
- create: claim count mismatch → `409`, nothing inserted; mixed providers → `409`;
- repositories always called with the `TenantContext` shop.

**Integration** (`SettlementIntegrationTest extends MongoIntegrationTestBase`):
- end to end with the mock: 3 delivered + 1 returned parcels → 4 `OPEN` rows with the expected
  payouts; create a settlement of all 4 → `expectedAmount` = their sum; shipments `IN_SETTLEMENT`;
- **double inclusion**: the same shipment in a second settlement → `409 SHIPMENT_NOT_SETTLEABLE`,
  nothing created; **two parallel creates** with an overlapping shipment → exactly one `201`,
  the other `409`, each shipment in exactly one settlement; repeat `requestId` → same settlement;
- **difference**: expected `117750 + 59400 − 6000`, payment of the exact sum → `SETTLED`,
  difference `0`; payment of `500` less → `PARTIAL`, difference `−500`;
- **partial payment**: two payments that together match → `PARTIAL` then `SETTLED`,
  `receivedAt` = second payment; a third → `409 SETTLEMENT_CLOSED`; same payment `requestId`
  twice → one payment;
- overpayment → `SETTLED`, positive difference;
- dispute → `DISPUTED` with reason; payment while disputed still adds up; resolve → status from
  amounts;
- void a `PENDING` settlement → `VOID`, its shipments `OPEN` again and usable in a new settlement;
  void with a payment → `409 INVALID_SETTLEMENT_STATUS`; `VOID` excluded from the summary;
- **locked**: a late `delivered` webhook with a different `collectedAmount` for a settled shipment
  → shipment money fields unchanged, event note stored, settlement unchanged; fees PATCH → `409`;
- missing fees: a `delivered` webhook without fees → shipment in "missing fees", not in unsettled; PATCH fees →
  appears in unsettled;
- summary per provider matches the lists; decimal amount → `400 MALFORMED_REQUEST`.

**Controller** (`SettlementControllerTest`): `ACCOUNTANT` can do everything; `MODERATOR` and
`PACKER` → `403` on every endpoint; `PLATFORM_ADMIN` → `403`; no token → `401`; validation `400`s.

**`TenantIsolationTest` → `@Nested class CodSettlements`** (`assertHiddenFromOtherShop`):
- A with B's settlement id → `404` on `GET`, `payments`, `dispute`, `resolve`; B unchanged;
- A creates a settlement with B's shipment id (alone, or mixed with A's) → `404`, nothing created,
  A's shipments still `OPEN`, B's untouched; A's fees PATCH on B's shipment → `404`;
- unsettled list, missing-fees list, settlement list and summary show only A's data;
- `"shopId": "<B>"` in create / payment bodies → ignored;
- A and B both have `STL-1`; a `requestId` used by B does not block A.

A module is done only when these pass (CLAUDE.md).

---

## 9. Out of scope

Importing the courier's payout statement (CSV / API) and matching it automatically, bank
reconciliation, accounting exports, per-order profit reports, reconciling bKash / Nagad advances,
shipments without a courier booking.

---

## 10. Resolved questions

Decided on 2026-11-29 (all recommended defaults):

1. **Shipment fields**: `courierCharge`, `codFee`, `returnFee` replace `courierFee` (read as a
   fallback for old documents) (§2).
2. **Returned shipments**: deduction = `returnFee` only; the mock's `returnFee` = the delivery
   charge of the zone (§2).
3. **Missing fees**: manual entry (`PATCH /cod/shipments/{id}/fees`) until the shipment is in a
   settlement; missing `collectedAmount` = `codAmount` (§2, §5).
4. **Disputes**: resolvable back to the status from the amounts; payments allowed while disputed (§4).
5. **Overpayment**: `SETTLED` with a positive difference (§4).
6. **Permissions**: new `COD_VIEW` / `COD_MANAGE`, owner + accountant by default, one-time
   migration (§1, §7).
7. **Undo**: void a `PENDING` settlement without payments; shipments go back to `OPEN`; no
   removing single items (§4).
8. **Number**: per-shop `STL-n`, plus an optional `providerReference` (§3).
9. **Period**: derived from the items' `finishedAt`, editable (§3).
10. **Scope**: courier shipments only (`DELIVERED` / `RETURNED`), max 500 per settlement (§1).
11. **Frontend**: separate task after the backend is built and tested.

No open questions remain.
