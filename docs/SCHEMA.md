# SellerDesk — MongoDB Schema (Phase 1, courier, returns and COD: Phase 2, expenses: Phase 3)

Collections: `shops`, `users`, `otp_tokens`, `products` (variants embedded),
`stock_movements`, `customers`, `orders` (items embedded as snapshots).

Legend: **Req** = required (`Y`) or optional (`N`). Types are BSON types.

---

## 1. Conventions

| Topic | Rule | Why |
|-------|------|-----|
| IDs | `_id` is `ObjectId`. Java field type is `String`. | Spring converts `@Id String` to `ObjectId` automatically. |
| References | Stored as `ObjectId`; in Java `String` + `@Field(targetType = FieldType.OBJECT_ID)`. | Without this, Spring stores non-`@Id` strings as **strings**, and a query with an `ObjectId` silently matches nothing. One type everywhere avoids this classic bug. |
| Tenant field | Every tenant-owned document has `shopId: ObjectId` (required). | Multi-tenancy rule. |
| Timestamps | `createdAt`, `updatedAt`: `Date` (UTC), set by Spring auditing. | |
| Optimistic lock | `version: Int64` (`@Version`) on `shops`, `users`, `products`, `customers`, `orders`. | Two staff editing the same order: the second save gets `409 CONCURRENT_MODIFICATION` instead of silently overwriting. |
| Money | `Int64` in **poisha** (1 BDT = 100 poisha). | Floating point (`double`) cannot represent 0.10 exactly. `BigDecimal` works but Spring Data stores it as a **string** by default (sorting/summing breaks) unless every field is annotated for `Decimal128`. Integers are simplest and exact. |
| Phone | Bangladeshi mobile normalized to 11 digits `01XXXXXXXXX` before saving, always through `common.phone.BdPhone` (DTOs validate with `@BdMobile`). `+8801...`, `8801...`, `00880...`, separators and Bangla digits are converted. Stored regex `^01[3-9]\d{8}$`. | Uniqueness on phone only works if every copy has the same format. |
| Email | Trimmed, lowercased before saving. | Same reason. |
| Enums | Stored as strings (`"CONFIRMED"`). | Readable in Atlas; safe to reorder in Java. |
| Deletion | No hard delete of business data in Phase 1. Use `status` (`ARCHIVED`, `DISABLED`). Only exception: a product never used by any order or stock movement may be deleted (`docs/modules/PRODUCT.md`). | Orders and movements reference products/customers; deleting would break history. An unused product has no history to break. |

### Embedded vs referenced: the rule we follow

Embed when the child is **bounded**, **always read with the parent**, and **must change
atomically with it**. Reference when the child **grows without limit** or is **shared /
queried on its own**.

| Data | Choice | Reason |
|------|--------|--------|
| Product → variants | **Embed** | Bounded (cap: 100 per product). Always shown together. Stock update on one variant is atomic on one document. |
| Variant → stock levels | **Embed** (in variant) | Inventory list = read products, no join. Reserve is one atomic conditional update. |
| Stock movement log | **Separate collection** | Grows forever. Would eventually hit the 16 MB document limit if embedded. Queried by date/type on its own. |
| Order → items | **Embed as snapshot** | Bounded. An order must show what was sold at that time even if the product is later renamed, repriced or archived. |
| Order → customer | **Reference** (`customerId`) **+ snapshot** (name, phone, address) | Reference for "this customer's orders". Snapshot so the printed address is the address used at that time. |
| Order → status history | **Embed** | Bounded (≤ ~8 entries). Always shown with the order. |
| Customer → orders | **Not embedded**; query `orders` by `customerId` | Unbounded. |
| Customer → order stats | **Embed counters** (denormalized) | Customer list can show "12 orders, 2 returned" without aggregating orders. Updated in the same transaction as the order status change. |
| User → shop | **Reference** (`shopId`) | Users are queried per shop. |
| Customer → addresses | **Embed** | Bounded (cap: 5). |

---

## 2. `shops`

Not tenant-owned in the usual sense: the document's `_id` **is** the `shopId`.

| Field | Type | Req | Notes |
|-------|------|-----|-------|
| `_id` | ObjectId | Y | = `shopId` everywhere else |
| `name` | String | Y | 2–100 chars |
| `ownerUserId` | ObjectId | Y | → `users._id` |
| `phone` | String | Y | normalized |
| `email` | String | N | business contact email |
| `address` | Object `Address` | N | see §5 |
| `facebookPageUrl` | String | N | |
| `logo` | Object | N | `{url, publicId, width, height, bytes, format}`; file in Cloudinary under `sellerdesk/{shopId}/logo/{random id}`. `publicId` is never sent to clients. |
| `status` | String | Y | `ACTIVE`, `SUSPENDED` |
| `suspendedAt` | Date | N | set when suspended, cleared when re-activated |
| `suspendedBy` | ObjectId | N | platform admin user id; cleared when re-activated |
| `suspendReason` | String | N | ≤ 300 chars; cleared when re-activated |
| `settings.deliveryChargeInsideDhaka` | Int64 | Y | poisha, `0`–`500000`, default `6000` (৳60) |
| `settings.deliveryChargeOutsideDhaka` | Int64 | Y | poisha, `0`–`500000`, default `12000` (৳120) |
| `settings.defaultLowStockThreshold` | Int32 | Y | `0`–`100000`, default `5` |
| `settings.orderNumberPrefix` | String | Y* | 2–6 uppercase letters/digits, default `SD`. *Missing in shops created before it existed: read as `SD` (see below). |
| `settings.stalePendingHours` | Int32 | N | `1`–`168`, missing = 24: a `PENDING` order older than this gets a notification |
| `settings.emailNotifications` | Object | N | `{dailySummary, settlementDifference, lowStockDigest}` booleans, missing = all `false` |
| `orderSeq` | Int64 | Y | last used order number; incremented atomically |
| `settlementSeq` | Int64 | N | last used COD settlement number (`STL-n`); incremented atomically like `orderSeq`; missing = 0 |
| `version`, `createdAt`, `updatedAt` | | Y | |

**Indexes:** `{ ownerUserId: 1 }` unique; `{ status: 1, createdAt: -1 }` (documented cross-tenant exception for `platform.repository`).

**Writes.** Settings and logo changes use a targeted `$set` / `$unset` of their own fields
(`ShopQueryRepository`), never a full-document `save`: a `save` of a shop loaded before an order
was created would write back the old `orderSeq` and reuse an order number.

**Defaults for existing shops.** New settings fields get their default **on read**: the
`ShopSettings` record replaces a missing (`null`) `orderNumberPrefix` with `SD`. No migration
script; the next `PUT /shop` stores the field. `logo` is optional, so a missing field means "no logo".

**Logo files.** Same pipeline as product images (`docs/modules/PRODUCT.md` §4): orphan cleanup task
before the upload, `$set` of the new logo + `REMOVED` task for the old file in one transaction.

**Order numbers.** Per-shop sequence: `findAndModify({_id: shopId}, {$inc: {orderSeq: 1}}, returnNew)`
(`ShopService.nextOrderNumber()`; it does not change the shop's `version` or `updatedAt`).
Atomic, no extra `counters` collection. Done **outside** any transaction: if it were inside,
two concurrent order creations would conflict on the shop document and one would have to retry.
Trade-off: a failed order creation leaves a gap in numbers (#1041 then #1043). Acceptable.

---

## 3. `users`

One user belongs to **at most one shop** in Phase 1.

| Field | Type | Req | Notes |
|-------|------|-----|-------|
| `_id` | ObjectId | Y | |
| `email` | String | Y | lowercase; login identity |
| `passwordHash` | String | N | BCrypt hash. Never returned by the API. |
| `name` | String | Y | |
| `phone` | String | N | normalized |
| `shopId` | ObjectId | N | required for all roles except `PLATFORM_ADMIN` (null) |
| `role` | String | Y | `PLATFORM_ADMIN`, `SHOP_OWNER`, `MODERATOR`, `PACKER`, `ACCOUNTANT` |
| `permissions` | Array\<String\> | Y | effective permissions; starts as role defaults (`SECURITY.md` §3) |
| `status` | String | Y | `PENDING_VERIFICATION` (registered, email not verified yet), `ACTIVE`, `DISABLED`. Staff are created `ACTIVE` when they accept an invitation (`staff_invitations`, `modules/STAFF.md`). Only `ACTIVE` users can log in. |
| `tokenVersion` | Int32 | Y | starts `0`; incremented on logout / disable / role or permission change / password change. Invalidates all tokens. |
| `invitedBy` | ObjectId | N | → `users._id` |
| `lastLoginAt` | Date | N | |
| `version`, `createdAt`, `updatedAt` | | Y | |

**Indexes:**
- `{ email: 1 }` **unique** (global: one account per email).
- `{ shopId: 1, role: 1 }`: staff list.

**Trade-off:** global unique email means a person cannot be staff in two shops at once.
Supporting that needs a separate `memberships` collection and a "choose shop" step at login.
Deferred; the `shopId` claim design does not block adding it later.

### `staff_invitations` (tenant-owned)

Pending, accepted and cancelled staff invitations. Fields and indexes: `modules/STAFF.md` §2
(`shopId`, `email`, `role`, `permissions`, `status` `PENDING`/`ACCEPTED`/`CANCELLED`, `tokenHash`
(SHA-256, never the token), `expiresAt`, `invitedBy`, `sendCount`, `lastSentAt`, `recentSends`,
`acceptedUserId`, `version`). The `users` document is only created on accept.

---

## 4. `otp_tokens`

| Field | Type | Req | Notes |
|-------|------|-----|-------|
| `_id` | ObjectId | Y | |
| `email` | String | Y | lowercase |
| `purpose` | String | Y | `EMAIL_VERIFICATION`, `PASSWORD_RESET`. A code only works for its own purpose. |
| `codeHash` | String | Y | BCrypt hash of the 6-digit code. Plain code is **never** stored. |
| `attempts` | Int32 | Y | verify tries so far; max 5. Incremented atomically **before** the code is compared. |
| `expiresAt` | Date | Y | `createdAt + 10 min`. After this the code is rejected. |
| `purgeAt` | Date | Y | `createdAt + 1 h`. TTL field: MongoDB deletes the document after this. |
| `consumedAt` | Date | N | set when used successfully |
| `createdAt` | Date | Y | |

**Indexes:**
- `{ purgeAt: 1 }` with **`expireAfterSeconds: 0`**: TTL index. MongoDB deletes the
  document once `purgeAt` is in the past.
- `{ email: 1, purpose: 1, createdAt: -1 }`: find latest OTP; count requests per hour for rate limiting.

**Why two dates:** the "max 5 codes per hour" limit counts this collection's documents from the
last hour. If MongoDB deleted a document at `expiresAt` (10 min), the count would forget it.
So validity (`expiresAt`, checked by the service) and cleanup (`purgeAt`, TTL) are separate.

**TTL limitation (important):** the TTL background job runs about **every 60 seconds** and
can lag further under load. So the TTL index is **only cleanup**. The service always checks
`expiresAt > now && consumedAt == null && attempts < 5` itself.

**Only the newest code counts:** verify always loads the latest document for
`{email, purpose}`. Requesting a new code makes every older one useless without deleting it.

---

## 5. Shared embedded type: `Address`

| Field | Type | Req | Notes |
|-------|------|-----|-------|
| `line` | String | Y | house/road/area free text |
| `area` | String | N | thana / upazila |
| `district` | String | Y | |
| `zone` | String | Y | `INSIDE_DHAKA`, `OUTSIDE_DHAKA` (decides default delivery charge) |
| `note` | String | N | landmark |

---

## 6. `products` (variants embedded)

| Field | Type | Req | Notes |
|-------|------|-----|-------|
| `_id` | ObjectId | Y | |
| `shopId` | ObjectId | Y | |
| `name` | String | Y | |
| `nameLower` | String | Y | lowercase copy for prefix search |
| `description` | String | N | |
| `category` | String | N | free text in Phase 1 (display form) |
| `categoryKey` | String | N | lowercase `category`, for filter and distinct |
| `images` | Array\<ProductImage\> | Y | 0–8, first = cover: `{imageId, url, publicId, width, height, bytes, format}`. Uploaded to Cloudinary through the backend (`docs/modules/PRODUCT.md` §4). |
| `status` | String | Y | `ACTIVE`, `ARCHIVED` |
| `minPrice`, `maxPrice` | Int64 | N | poisha, over active variants; recomputed on every variant write (sort, price range) |
| `variants` | Array\<Variant\> | Y | 1–100 items |
| `version`, `createdAt`, `updatedAt`, `createdBy` | | Y | |

**`Variant`**

| Field | Type | Req | Notes |
|-------|------|-----|-------|
| `variantId` | ObjectId | Y | generated by the app; stable forever |
| `sku` | String | Y | uppercase; unique per shop; immutable |
| `name` | String | Y | e.g. "Red / M"; defaults to the attribute values joined by " / " |
| `attributes` | Object (map String→String) | N | `{ "color": "Red", "size": "M" }` |
| `price` | Int64 | Y | selling price, poisha |
| `costPrice` | Int64 | N | poisha |
| `lowStockThreshold` | Int32 | N | falls back to shop default |
| `active` | Boolean | Y | inactive variants cannot be ordered; never removed (old orders refer to them) |
| `stock.onHand` | Int32 | Y | ≥ 0; physical units |
| `stock.reserved` | Int32 | Y | ≥ 0; held by CONFIRMED/PACKED orders |
| `stock.available` | Int32 | Y | **always = onHand − reserved** |

**Why store `available` if it can be computed?** To make reservation one atomic, index-free
conditional update:

```
filter: { _id: P, shopId: S, variants: { $elemMatch: { variantId: V, "stock.available": { $gte: q } } } }
update: { $inc: { "variants.$.stock.reserved": q, "variants.$.stock.available": -q } }
```

If `modifiedCount == 0`, there was not enough stock. No read-then-write race: two orders
grabbing the last unit cannot both succeed. Expressing `onHand − reserved ≥ q` without the
stored field would need `$expr` inside `$elemMatch`, which MongoDB does not support well.
Cost: three numbers must stay consistent. Rule: only `InventoryService` writes `stock.*`, and
every update changes them together.

**Indexes:**
- `{ shopId: 1, "variants.sku": 1 }` **unique**: SKU unique per shop.
- `{ shopId: 1, status: 1, nameLower: 1 }`: list and prefix search.
- `{ shopId: 1, "variants.variantId": 1 }`: lookup by variant (orders, adjustments).
- `{ shopId: 1, status: 1, categoryKey: 1, nameLower: 1 }`: category filter, distinct categories.
- `{ shopId: 1, status: 1, updatedAt: -1 }`: default sort "recently updated".

**Lost-update rule:** after create, the product module never saves the whole document.
It uses targeted `$set` updates with `{_id, shopId, version}` in the filter, so it can never
write back stale `stock.*` numbers over a concurrent Inventory `$inc`.

**MongoDB limitation: unique index on an array field.** A unique multikey index stops two
**different** products from sharing a SKU, but it does **not** stop the **same** product
from having two variants with the same SKU. The service must check duplicates inside one
product before saving.

**Search limitation:** case-insensitive "contains" search (`/shirt/i`) cannot use an index
efficiently. Phase 1 uses prefix search on `nameLower` (`^shirt`), which can. If sellers need
full-text search later, use Atlas Search (separate index, no schema change).

**Low-stock filter:** comparing two fields (`available ≤ lowStockThreshold`) cannot use an
index. It runs as an aggregation (`$match shopId` → `$unwind variants` → `$match $expr`).
Fine because it only scans one shop's products.

**Contention trade-off:** all variants of a product share one document, so two orders for
different sizes of the same hot product write the same document. Inside transactions this
causes `WriteConflict` and a retry (§11). Acceptable at F-commerce volumes. If it ever
becomes a bottleneck, stock can move to its own `inventory_items` collection.

---

## 7. `stock_movements` (append-only log)

Full design: `modules/INVENTORY.md` §3–§4 (built: `inventory.model.StockMovement`). Summary:

| Field | Type | Req | Notes |
|-------|------|-----|-------|
| `_id` | ObjectId | Y | |
| `shopId` | ObjectId | Y | |
| `productId` | ObjectId | Y | |
| `variantId` | ObjectId | Y | |
| `sku` | String | Y | snapshot |
| `variantName` | String | Y | snapshot |
| `type` | String | Y | `INITIAL`, `RESTOCK`, `ADJUSTMENT`, `RESERVE`, `RELEASE`, `DEDUCT`, `RETURN` |
| `onHandDelta` | Int32 | Y | signed change of `onHand` |
| `reservedDelta` | Int32 | Y | signed change of `reserved` |
| `onHandAfter`, `reservedAfter`, `availableAfter` | Int32 | Y | balances after the change (from `findAndModify` returning the new document) |
| `reasonCode` | String | N | `ADJUSTMENT` only, required: `DAMAGED`, `LOST`, `FOUND`, `COUNT_CORRECTION`, `OTHER` |
| `note` | String | N | ≤ 200; required when `reasonCode = OTHER` |
| `orderId` | ObjectId | N | for order-driven movements |
| `orderNumber` | String | N | display snapshot, e.g. `SD-1042` |
| `returnId` | ObjectId | N | `RETURN` movements only: the return that was received (§9b) |
| `requestId` | String | N | client UUID for restock / adjustment (idempotency) |
| `createdBy` | ObjectId | Y | → `users._id` |
| `createdByName` | String | Y | snapshot |
| `createdAt` | Date | Y | |

**`type` values and their effect** (`q` > 0)

| type | onHand | reserved | available | Trigger |
|------|--------|----------|-----------|---------|
| `INITIAL` | +q | | +q | first stock-in of a variant (automatic; products are created with stock 0) |
| `RESTOCK` | +q | | +q | stock-in (purchase) |
| `ADJUSTMENT` | ±q | | ±q | manual correction, `reasonCode` required; a decrease cannot make available < 0 |
| `RESERVE` | | +q | −q | order → CONFIRMED |
| `RELEASE` | | −q | +q | CONFIRMED/PACKED order → CANCELLED |
| `DEDUCT` | −q | −q | | order → SHIPPED |
| `RETURN` | +q | | +q | a return is received: restockable units only (§9b) |

**Indexes:**
- `{ shopId: 1, variantId: 1, createdAt: -1 }`: history of one variant.
- `{ shopId: 1, createdAt: -1 }`: shop-wide log with date filter.
- `{ shopId: 1, productId: 1, createdAt: -1 }`: history of one product; "is this product used?".
- `{ shopId: 1, orderId: 1 }`, partial (`orderId` exists): movements of one order.
- `{ shopId: 1, returnId: 1 }`, partial (`returnId` exists): movements of one return.
- `{ shopId: 1, requestId: 1 }` **unique**, partial (`requestId` exists): idempotency.

Never updated or deleted. Corrections are new movements.

---

## 8. `customers`

Full design: `modules/CUSTOMER.md` §2 (built: `customer.model.Customer`).

| Field | Type | Req | Notes |
|-------|------|-----|-------|
| `_id` | ObjectId | Y | |
| `shopId` | ObjectId | Y | |
| `name` | String | Y | 1–100, trimmed, single spaces |
| `nameLower` | String | Y | for prefix search and sort |
| `phone` | String | Y | `01XXXXXXXXX` (BdPhone); unique per shop |
| `altPhone` | String | N | normalized; not unique; differs from `phone` |
| `phoneKeys` | Array\<String\> | Y | `[phone, altPhone?]`: phone prefix search |
| `phoneKeysReversed` | Array\<String\> | Y | the same numbers reversed: "ends with" search |
| `facebookProfileUrl` | String | N | |
| `addresses` | Array\<CustomerAddress\> | Y | 0–5: `{addressId, label?, line, area?, district, zone, note?, isDefault}`; exactly one default when not empty |
| `addressRevision` | Int32 | Y | +1 on every address change; address updates compare-and-set on it. Internal. |
| `note` | String | N | ≤ 1000 |
| `tags` | Array\<String\> | Y | 0–10, as typed |
| `tagKeys` | Array\<String\> | Y | lowercase `tags` |
| `status` | String | Y | `ACTIVE`, `ARCHIVED` (no delete) |
| `stats.totalOrders` | Int32 | Y | orders created |
| `stats.deliveredOrders` | Int32 | Y | |
| `stats.returnedOrders` | Int32 | Y | orders that came back without being delivered (RTO) |
| `stats.returnedAfterDeliveryOrders` | Int32 | Y | delivered orders with at least one return (once per order); missing = 0 |
| `stats.cancelledOrders` | Int32 | Y | |
| `stats.totalSpent` | Int64 | Y | poisha, sum of delivered order totals |
| `stats.lastOrderAt` | Date | N | |
| `riskFlag` | Object | N | Phase 3 (`modules/RISK.md`): `{flag: REQUIRE_ADVANCE\|BLOCKED, reason, setBy, setByName, setAt}`; unset when `NONE` |
| `version`, `createdAt`, `updatedAt`, `createdBy` | | Y | `version` guards profile and status edits only |

**Indexes:**
- `{ shopId: 1, phone: 1 }` **unique**: the same phone can exist in two shops, but only once per shop.
- `{ shopId: 1, status: 1, nameLower: 1 }`: name prefix search, sort by name.
- `{ shopId: 1, status: 1, createdAt: -1 }`: default list.
- `{ shopId: 1, phoneKeys: 1 }`, `{ shopId: 1, phoneKeysReversed: 1 }`: phone search (multikey).
- `{ shopId: 1, tagKeys: 1 }`: tag filter and tag list (multikey).

**Writes.** Only `create` saves the whole document. Profile/status: targeted `$set` with
`{_id, shopId, version}`. Addresses: the array is replaced with a compare-and-set on
`addressRevision`. Counters: `$inc` / `$max` through `CustomerService.record*`, inside the order
transaction. So an edit can never write back old counters.

Stats are denormalized: fast to read, but they must be updated in the same transaction as
the order status change, or they drift. A rebuild-from-orders admin task can repair them if needed.

---

## 9. `orders` (items embedded as snapshots)

Full design: `modules/ORDER.md` §2–§4 (built: `order.model.Order`). Summary:

| Field | Type | Req | Notes |
|-------|------|-----|-------|
| `_id` | ObjectId | Y | |
| `shopId` | ObjectId | Y | |
| `orderNumber` | Int64 | Y | per-shop sequence from `shops.orderSeq` (taken outside the transaction) |
| `orderNumberPrefix` | String | Y | copy of `settings.orderNumberPrefix` at creation; shown as `SD-1042` |
| `requestId` | String | N | client UUID from create (idempotency) |
| `customerId` | ObjectId | Y | fixed after create |
| `customer.name`, `customer.phone`, `customer.address` | | Y | snapshot; `address` is the delivery `Address` (§5) |
| `items` | Array\<OrderItem\> | Y | 1–50, unique `variantId` |
| `subtotal` | Int64 | Y | Σ `lineTotal` |
| `discount` | Int64 | Y | `0`–`subtotal` |
| `deliveryCharge` | Int64 | Y | `0`–`500000`; default from shop settings by zone |
| `total` | Int64 | Y | `subtotal − discount + deliveryCharge` |
| `advancePaid` | Int64 | Y | `0`–`total` |
| `codAmount` | Int64 | Y | `total − advancePaid` |
| `status` | String | Y | `PENDING`, `CONFIRMED`, `PACKED`, `SHIPPED`, `DELIVERED`, `CANCELLED`, `RETURNED` |
| `statusHistory` | Array | Y | `{from, to, at, by, byName, note}` |
| `edits` | Array | Y | `{at, by, byName, fields, summary}`, last 50 |
| `source` | String | Y | `FACEBOOK`, `MESSENGER`, `WHATSAPP`, `PHONE`, `OTHER` |
| `note` | String | N | internal note, ≤ 1000 |
| `shipping.courierName`, `shipping.trackingId` | String | N | typed at `/ship`, or set by the courier module at pickup (courier name, tracking code) |
| `cancelReason`, `returnReason` | String | N | |
| `riskSnapshot` | Object | N | Phase 3 (`modules/RISK.md`): `{score, level, reasons[{code, weight}], flag, rulesVersion}`, written once at create |
| `deliveredAt`, `returnedAt`, `cancelledAt` | Date | N | when the order reached that final status (set by the transition; older orders backfilled once from `statusHistory`); analytics date ranges |
| `createdBy`, `createdByName` | | Y | |
| `version`, `createdAt`, `updatedAt` | | Y | |

**`OrderItem`** (snapshot, never re-read from the product): `productId`, `variantId`, `sku`,
`productName`, `variantName`, `unitPrice` (Int64), `quantity` (Int32, 1–999), `lineTotal`
(Int64), `returnedRestocked` (Boolean, set only by the one-step `POST /orders/{id}/return`),
`returnableQuantity` (Int32, units that can still be returned: `quantity` at create / PENDING edit,
lowered by every return with a conditional `$inc`; missing on older orders = `quantity`, set on
their first return), `unitCost` (Int64, nullable: the variant's `costPrice` when the item was added;
`null` or missing = unknown, never 0; §9e).

**Indexes:**
- `{ shopId: 1, orderNumber: 1 }` **unique**.
- `{ shopId: 1, createdAt: -1, _id: -1 }`: default list, date range.
- `{ shopId: 1, status: 1, createdAt: -1, _id: -1 }`: pipeline tabs, one or more statuses (+ date).
- `{ shopId: 1, source: 1, createdAt: -1, _id: -1 }`: source filter.
- `{ shopId: 1, "customer.phone": 1, createdAt: -1, _id: -1 }`: search by phone.
- `{ shopId: 1, customerId: 1, createdAt: -1 }`: customer order history.

The list sorts by `createdAt, _id` (`_id` breaks ties, so pages never overlap). The list indexes
end with exactly these two fields, so MongoDB reads the rows in index order and never sorts in
memory; `OrderListIntegrationTest` checks this with `explain`. The first build used indexes
named `shopId_status_createdAt`, `shopId_createdAt` and `shopId_customerPhone_createdAt`; a
database that still has them can drop them (`db.orders.dropIndex(name)`), nothing uses them.
- `{ shopId: 1, requestId: 1 }` **unique**, partial (`requestId` exists): idempotent create.
- `{ shopId: 1, "items.productId": 1 }`: "is this product used?".
- `{ shopId: 1, deliveredAt: 1 }`, `{ shopId: 1, returnedAt: 1 }`, partial (field exists): analytics
  "delivered / returned in a range" (`modules/ANALYTICS.md`).
- `{ shopId: 1, customerId: 1, status: 1 }` and `{ shopId: 1, customerId: 1, returnedAt: -1 }` partial (`returnedAt` exists): customer risk counts (`modules/RISK.md`).

### Status transitions and side effects

| From → To | Stock effect | Customer stats | Editable after? |
|-----------|--------------|----------------|-----------------|
| (create) → PENDING | none | `totalOrders +1`, `lastOrderAt` | everything except the customer |
| PENDING → CONFIRMED | `RESERVE` each item | | address, note |
| CONFIRMED → PACKED | none | | address, note |
| PACKED → SHIPPED | `DEDUCT` each item | | note only |
| SHIPPED → DELIVERED | none | `deliveredOrders +1`, `totalSpent += total` | none |
| SHIPPED → RETURNED | none here: `RETURN` for restockable units when the return is received (§9b) | `returnedOrders +1` | none |
| PENDING → CANCELLED | none | `cancelledOrders +1` | none |
| CONFIRMED / PACKED → CANCELLED | `RELEASE` each item | `cancelledOrders +1` | none |

Any other transition → `409 INVALID_STATUS_TRANSITION`; already in the target status → no-op.
The status update is conditional on `{ _id, shopId, status: <from> }` and runs in one
transaction with the stock and customer writes (`modules/ORDER.md` §6).

---

## 9a. `shipments` (courier bookings, Phase 2)

Full design: `modules/COURIER.md` §3 (built: `courier.model.Shipment`). Owner: `courier`. One
document per booking attempt; a failed or cancelled booking stays as history. Inserted once, then
only conditional updates that state the expected status.

| Field | Type | Req | Notes |
|-------|------|-----|-------|
| `_id` | ObjectId | Y | also the `merchantRef` sent to the courier |
| `shopId` | ObjectId | Y | |
| `orderId` | ObjectId | Y | → `orders._id` |
| `orderNumber` | String | Y | display snapshot, `SD-1042` |
| `provider` | String | Y | `MOCK` (later `STEADFAST`, `PATHAO`) |
| `merchantRef` | String | Y | `_id` as hex; the courier deduplicates bookings on it |
| `consignmentId`, `trackingCode` | String | N | from the courier, set when `CREATED` |
| `status` | String | Y | `BOOKING`, `CREATED`, `PICKED_UP`, `IN_TRANSIT`, `DELIVERED`, `RETURNED`, `CANCELLED`, `FAILED` |
| `active` | Boolean | Y | `true` for `BOOKING` … `IN_TRANSIT`; for the partial indexes |
| `codAmount` | Int64 | Y | poisha, copy of the order's `codAmount` |
| `collectedAmount` | Int64 | N | poisha, as reported by the courier on delivery |
| `courierFee` | Int64 | N | before the COD module: the one fee reported. Read only as a fallback (delivery charge / return fee), never written again |
| `courierCharge`, `codFee` | Int64 | N | poisha, delivery charge and COD commission, set on `DELIVERED` (courier or manual entry) |
| `returnFee` | Int64 | N | poisha, set on `RETURNED` |
| `expectedPayout` | Int64 | N | signed: delivered `collected − courierCharge − codFee` (collected missing = `codAmount`); returned `−returnFee`. Missing while a needed fee is unknown |
| `finishedAt` | Date | N | when the courier reported `DELIVERED` / `RETURNED` |
| `settlementState` | String | N | `OPEN` (ready for a settlement), `IN_SETTLEMENT`; missing = not ready |
| `settlementId` | ObjectId | N | → `cod_settlements._id`; while set, the money fields are locked |
| `codMismatch` | Boolean | N | `collectedAmount ≠ codAmount` |
| `recipient` | Object | Y | `{name, phone, address}` snapshot |
| `note` | String | N | ≤ 200, for the rider |
| `itemCount` | Int32 | Y | units in the parcel |
| `bookingAttempts` | Int32 | Y | booking calls made |
| `nextAttemptAt` | Date | N | `BOOKING` after a timeout: next retry |
| `failureReason`, `needsManualCheck`, `cancelReason` | | N | |
| `lastEventAt` | Date | N | last courier event or successful poll (tracking sweep) |
| `lastTrackedAt` | Date | N | last call to the courier's track API (throttle) |
| `events` | Array | Y | `{at, source, status, providerStatus, providerTime, eventKey, ignored, note}`, last 100 |
| `createdBy`, `createdByName`, `version`, `createdAt`, `updatedAt` | | Y | |

**Indexes:**
- `{ shopId: 1, orderId: 1, createdAt: -1 }`: shipments of an order.
- `{ shopId: 1, orderId: 1 }` **unique**, partial (`active: true`): one active shipment per order.
- `{ shopId: 1, status: 1, updatedAt: -1 }`: `GET /shipments?status=`.
- `{ provider: 1, consignmentId: 1 }` **unique**, partial (`consignmentId` exists): webhook routing.
- `{ status: 1, nextAttemptAt: 1 }`, partial (`status: "BOOKING"`): booking reconciler.
- `{ active: 1, lastEventAt: 1 }`, partial (`active: true`): tracking sweep.
- `{ status: 1, updatedAt: 1 }`, partial (`status: "RETURNED"`): returns sweep (§9b).
- `{ shopId: 1, provider: 1, settlementState: 1, finishedAt: -1 }`, partial (`settlementState: "OPEN"`):
  COD unsettled list and outstanding summary (§9c).

The last four do **not** start with `shopId`: the documented exception (§10). A webhook arrives
without a tenant, and the jobs run for all shops. Only `ShipmentRoutingRepository` uses them,
and it returns only `(shipmentId, shopId)`.

---

## 9b. `returns` (Phase 2)

Full design: `modules/RETURNS.md` §2 (built: `returns.model.ReturnRecord`). Owner: `returns`.
Inserted once, then only conditional updates that state the expected status (and for edits the
version). Never deleted: a wrong return is closed with a note.

| Field | Type | Req | Notes |
|-------|------|-----|-------|
| `_id` | ObjectId | Y | |
| `shopId` | ObjectId | Y | |
| `orderId` | ObjectId | Y | → `orders._id` |
| `orderNumber` | String | Y | display snapshot, `SD-1042` |
| `orderNumberValue` | Int64 | Y | the number alone, for search |
| `customerId` | ObjectId | Y | snapshot from the order |
| `customerName`, `customerPhone` | String | Y | snapshot, so the list needs no join |
| `shipmentId` | ObjectId | N | the returned courier shipment (RTO) |
| `kind` | String | Y | `RTO` (order was `SHIPPED`) or `AFTER_DELIVERY` |
| `source` | String | Y | `COURIER` (automatic) or `MANUAL` |
| `status` | String | Y | `EXPECTED`, `RECEIVED`, `CLOSED` |
| `reason` | String | Y | `CUSTOMER_REFUSED`, `UNREACHABLE`, `WRONG_ITEM`, `DAMAGED`, `OTHER` |
| `items` | Array\<ReturnItem\> | Y | 1–50, one per variant |
| `returnShippingLoss` | Int64 | N | poisha, `0`–`500000`; required before `CLOSED` |
| `notes` | String | N | ≤ 1000; required for `OTHER` and for closing an `EXPECTED` return |
| `requestId` | String | N | client UUID of a manual create (lowercase) |
| `createdBy`, `createdByName` | ObjectId, String | Y | a user, or the courier system actor |
| `receivedBy`, `receivedByName`, `receivedAt` | | N | set at `RECEIVED` |
| `closedBy`, `closedByName`, `closedAt` | | N | set at `CLOSED` |
| `version`, `createdAt`, `updatedAt` | | Y | |

**`ReturnItem`** (snapshot of the order item): `productId`, `variantId`, `sku`, `productName`,
`variantName`, `unitPrice` (Int64), `unitCost` (Int64, nullable, copied from the order item; §9e),
`expectedQuantity` (Int32), and from `RECEIVED` on
`restockableQuantity`, `damagedQuantity`, `missingQuantity` (Int32; sum = expected).

**Indexes:**
- `{ shopId: 1, status: 1, createdAt: -1, _id: -1 }`: status tabs.
- `{ shopId: 1, createdAt: -1, _id: -1 }`: default list, date range, search.
- `{ shopId: 1, orderId: 1, createdAt: -1 }`: returns of one order.
- `{ shopId: 1, shipmentId: 1 }` **unique**, partial (`shipmentId` exists): one return per returned
  shipment (a repeated courier event or the sweep cannot create a second one).
- `{ shopId: 1, requestId: 1 }` **unique**, partial (`requestId` exists): idempotent manual create.
- `{ shopId: 1, reason: 1, createdAt: -1, _id: -1 }`: reason filter.
- `{ shopId: 1, customerId: 1, createdAt: -1 }`: returns of one customer.

**Side effects** (all in one transaction with the return write): create → order
`items[].returnableQuantity −q` (conditional), a `SHIPPED` order → `RETURNED` with
`returnedOrders +1`, a `DELIVERED` order's first return → `returnedAfterDeliveryOrders +1`;
receive → one `RETURN` movement per restockable variant.

`migrations` (platform, not tenant-owned): one marker document per one-time data change, e.g.
`{_id: "2026-11-29-return-permissions", at}` (existing users got `RETURN_VIEW` / `RETURN_MANAGE`
from their role defaults once) and `2026-11-29-cod-permissions` (`COD_VIEW` / `COD_MANAGE`).

---

## 9c. `cod_settlements` (Phase 2)

Full design: `modules/COD.md` §3 (built: `cod.model.Settlement`). Owner: `cod`. One document per
courier payout. Inserted once, then only conditional updates on the version. Never deleted.

| Field | Type | Req | Notes |
|-------|------|-----|-------|
| `_id` | ObjectId | Y | |
| `shopId` | ObjectId | Y | |
| `number` | Int64 | Y | per-shop sequence (`shops.settlementSeq`), shown as `STL-12` |
| `provider` | String | Y | `CourierCode`; every item has it |
| `periodFrom`, `periodTo` | Date | N | Dhaka days; default first / last `finishedAt` of the items |
| `providerReference` | String | N | ≤ 100, the courier's payout id |
| `items` | Array\<SettlementItem\> | Y | 1–500 snapshots; empty once `VOID` |
| `voidedItems` | Array\<SettlementItem\> | N | `VOID` only: the items it held |
| `itemCount` | Int32 | Y | `items.size()` at creation (the list loads no items) |
| `expectedAmount` | Int64 | Y | Σ `items.expectedPayout`, server-computed, > 0 |
| `payments` | Array\<Payment\> | Y | max 20 |
| `receivedAmount` | Int64 | Y | Σ `payments.amount` |
| `difference` | Int64 | Y | `receivedAmount − expectedAmount` |
| `status` | String | Y | `PENDING`, `PARTIAL`, `SETTLED`, `DISPUTED`, `VOID` |
| `disputeReason`, `voidReason` | String | N | 1–500 |
| `notes` | String | N | ≤ 1000 |
| `receivedAt` | Date | N | latest `payments.receivedAt` |
| `requestId` | String | N | client UUID of the create (lowercase) |
| `createdBy`, `createdByName`, `version`, `createdAt`, `updatedAt` | | Y | |

**`SettlementItem`** (snapshot of the shipment): `shipmentId`, `orderId` (ObjectId), `orderNumber`,
`trackingCode`, `outcome` (`DELIVERED` / `RETURNED`), `codAmount`, `collectedAmount`, `courierCharge`,
`codFee`, `returnFee`, `expectedPayout` (Int64), `finishedAt`.

**`Payment`**: `amount` (Int64, ≥ 1), `receivedAt`, `method` (`BANK`, `BKASH`, `NAGAD`, `CASH`,
`OTHER`), `reference`, `requestId` (idempotency), `recordedBy`, `recordedByName`, `recordedAt`.

**Indexes:**
- `{ shopId: 1, number: 1 }` **unique**.
- `{ shopId: 1, status: 1, createdAt: -1, _id: -1 }`: list by status; open sums.
- `{ shopId: 1, provider: 1, createdAt: -1, _id: -1 }`: list by courier.
- `{ shopId: 1, "items.shipmentId": 1 }` **unique**, partial (`items.shipmentId` exists): a shipment
  can never be in two settlements (multikey; void settlements have no `items` and drop out).
- `{ shopId: 1, requestId: 1 }` **unique**, partial (`requestId` exists): idempotent create.

**Writes**: create = one transaction: insert, then claim the shipments with one conditional
`updateMany` (`settlementState: OPEN → IN_SETTLEMENT`); fewer claimed than asked → rollback. Void = one
transaction: status `VOID`, items → `voidedItems`, shipments back to `OPEN`.

---

## 9d. `notifications` (Phase 2)

Full design: `modules/NOTIFICATIONS.md` §2 (built: `notification.model.Notification`). Owner:
`notification`. One document per alert per shop (not per user). Inserted once; later only `readBy`
(`$addToSet`) and `email` change. Deleted by MongoDB itself after `expiresAt` (TTL).

| Field | Type | Req | Notes |
|-------|------|-----|-------|
| `_id` | ObjectId | Y | |
| `shopId` | ObjectId | Y | from `TenantContext` (request, or the job / listener's `SystemActorScope`) |
| `type` | String | Y | `LOW_STOCK`, `STALE_PENDING_ORDER`, `RETURN_RECEIVED`, `SETTLEMENT_DIFFERENCE`, `DAILY_SUMMARY` |
| `severity` | String | Y | `INFO`, `WARNING` (from the type) |
| `title`, `message` | String | Y | ≤ 120 / ≤ 500, plain text; money formatted from poisha on the server |
| `link` | Object | N | `{kind, id}`; `kind` ∈ `ORDER`, `RETURN`, `SETTLEMENT`, `VARIANT`, `INVENTORY`, `DASHBOARD` |
| `requiredPermission` | String | Y | who may see it (from the type) |
| `dedupeKey` | String | Y | e.g. `LOW_STOCK:{variantId}:{lastStockInMovementId}`, `STALE_PENDING:{orderId}`, `RETURN_RECEIVED:{returnId}`, `SETTLEMENT_DIFF:{settlementId}:{paymentCount}`, `DAILY:{yyyy-MM-dd}` |
| `readBy` | Array\<ObjectId\> | Y | users who marked it read |
| `email` | Object | N | `{status: SENT \| FAILED \| SKIPPED, at, error?}`; only when the shop opted in |
| `createdAt` | Date | Y | |
| `expiresAt` | Date | Y | `createdAt + 90 days` |

**Indexes:**
- `{ shopId: 1, dedupeKey: 1 }` **unique**: the same alert is never created twice (jobs and events
  are safe to repeat; a duplicate also sends no email).
- `{ shopId: 1, requiredPermission: 1, createdAt: -1, _id: -1 }`: the list and the unread count for
  the permissions the user has.
- `{ expiresAt: 1 }` **TTL** (`expireAfterSeconds: 0`): documented exception to "starts with
  `shopId`"; a TTL index has one field and is used only by MongoDB's own clean-up, never by a query.

`shops` is read across shops by `ShopRoutingRepository` (ids of active shops only) for the
scheduled jobs; each shop is then handled alone inside `SystemActorScope` (documented exception,
like `ShipmentRoutingRepository`).

---

## 9e. `expenses` (Phase 3)

Full design: `modules/PROFIT.md` §2 (built: `expense.model.Expense`). Owner: `expense`. Inserted once;
edits and archive are conditional updates (`{_id, shopId, version, archived: false}` /
`{_id, shopId, archived: false}`). Never deleted: archived expenses leave every total.

| Field | Type | Req | Notes |
|-------|------|-----|-------|
| `_id` | ObjectId | Y | |
| `shopId` | ObjectId | Y | from the JWT |
| `category` | String | Y | `ADS`, `PACKAGING`, `SALARY`, `RENT`, `UTILITIES`, `OTHER` |
| `amount` | Int64 | Y | poisha, `1`–`1,000,000,000` |
| `expenseDate` | Date | Y | the Dhaka day, stored as the instant of 00:00 Dhaka (`2026-11-15` → `2026-11-14T18:00:00Z`) |
| `note` | String | N | ≤ 500; required for `OTHER` |
| `requestId` | String | N | client UUID of the create (lowercase) |
| `archived` | Boolean | Y | |
| `archivedAt`, `archivedBy`, `archivedByName` | | N | |
| `createdBy`, `createdByName` | ObjectId, String | Y | |
| `updatedBy`, `updatedByName` | ObjectId, String | N | last edit |
| `version`, `createdAt`, `updatedAt` | | Y | |

**Indexes:**
- `{ shopId: 1, archived: 1, expenseDate: -1, _id: -1 }`: default list and range totals.
- `{ shopId: 1, archived: 1, category: 1, expenseDate: -1, _id: -1 }`: category filter.
- `{ shopId: 1, requestId: 1 }` **unique**, partial (`requestId` exists): idempotent create.

**Cost snapshots (Phase 3, `modules/PROFIT.md` §3):** `orders.items[].unitCost` and
`returns.items[].unitCost` (Int64, poisha, nullable). An order item copies the variant's `costPrice`
when it is added (create, or a new item in a PENDING edit; an existing item keeps its snapshot); a
return item copies the order item's. No `costPrice` → `null`. Documents written before Phase 3 have
no field, which reads as `null`: **unknown, never 0**. No backfill (decided): such orders are left
out of profit and reported. `returns` got two more indexes for profit: `{ shopId: 1, receivedAt: 1 }`
and `{ shopId: 1, closedAt: 1 }`, both partial (field exists).

`migrations` marker `2026-11-30-profit-permissions`: existing owners and accountants got
`PROFIT_VIEW` / `EXPENSE_MANAGE` once.

---

## 9f. `audit_logs` (Phase 3)

Full design: `modules/AUDIT.md` §3 (built: `audit.model.AuditLog`). Owner: `audit`. Append-only
(inserted asynchronously after commit; never updated or deleted by application code).

| Field | Type | Req | Notes |
|-------|------|-----|-------|
| `_id` | ObjectId | Y | |
| `shopId` | ObjectId | N | from `TenantContext` (`SHOP` scope), target shop (`PLATFORM` scope), or `null` |
| `scope` | String | Y | `SHOP` or `PLATFORM` |
| `action` | String | Y | `AuditAction` enum name |
| `targetType` | String | Y | `ORDER`, `PRODUCT`, `VARIANT`, `STAFF`, `SHOP`, `EXPENSE`, `CUSTOMER`, `SETTLEMENT`, `SUBSCRIPTION`, ... |
| `targetId` | String | N | id of the changed record |
| `actorId` | ObjectId | Y | user id or reserved `SystemActor` id |
| `actorName` | String | Y | snapshot of actor name |
| `actorRole` | String | N | `SHOP_OWNER`, `PLATFORM_ADMIN`, ...; `null` for system actors |
| `summary` | String | N | ≤ 200 chars, redacted |
| `details` | Map<String,String> | N | ≤ 20 keys, values ≤ 200 chars, redacted |
| `ip` | String | N | client IP (`X-Forwarded-For` first hop), `null` for jobs; never shown to shop owners |
| `createdAt` | Date | Y | |
| `expiresAt` | Date | Y | `createdAt + sellerdesk.audit.retention` (default `P365D`) |

**Indexes:**
- `{ shopId: 1, createdAt: -1, _id: -1 }`: default viewer list.
- `{ shopId: 1, action: 1, createdAt: -1, _id: -1 }`: action filter.
- `{ shopId: 1, actorId: 1, createdAt: -1, _id: -1 }`: actor filter.
- `{ shopId: 1, targetType: 1, targetId: 1, createdAt: -1 }`: target history.
- `{ expiresAt: 1 }` (`expireAfterSeconds: 0` TTL): automatic expiry (documented single-field exception).

---

## 9g. `subscriptions`, `subscription_usage`, `plan_requests` (Phase 3)

Full design: `modules/SUBSCRIPTION.md` §4 (built: `subscription.model.*`).

- **`subscriptions`**: `{_id, shopId (unique), plan (FREE|STARTER|PRO), status (ACTIVE|EXPIRED), currentPeriodStart, currentPeriodEnd, changedBy, changedByName, changedAt, version, createdAt, updatedAt}`. Indexes: `{ shopId: 1 }` unique; `{ plan: 1, currentPeriodEnd: 1 }` partial (`currentPeriodEnd` exists) for the scheduled expiry sweep (documented cross-tenant system query).
- **`subscription_usage`**: `{_id, shopId, period (YYYY-MM Asia/Dhaka), ordersCreated ($inc), expiresAt (period end + 400 days TTL)}`. Indexes: `{ shopId: 1, period: 1 }` unique; `{ expiresAt: 1 }` TTL (single-field exception).
- **`plan_requests`**: `{_id, shopId, requestId, fromPlan, toPlan, amount (poisha), payment {provider, reference, status, paidAt, failureReason, refundReference, refundedAt}, status (PENDING_APPROVAL|APPROVED|REJECTED|PAYMENT_FAILED|CANCELLED), decidedBy, decidedByName, decidedAt, decisionNote, createdBy, createdByName, createdAt, version}`. Indexes: `{ shopId: 1, createdAt: -1 }`; `{ shopId: 1, requestId: 1 }` unique partial; `{ status: 1, createdAt: 1 }` for platform review queue (documented exception).

---

## 10. Indexes: how they are created

Indexes are declared on model classes (`@Indexed`, `@CompoundIndex`) and created at startup
with `spring.data.mongodb.auto-index-creation: true`.
- Simple, and indexes live next to the model.
- Trade-off: on a large production collection, building a new index at startup can be slow.
  Before real data grows, switch to creating indexes in a deploy step and turn auto-creation off.
- Index creation at startup also makes sure collections exist before the first transaction.

Every tenant index starts with `shopId`. Reason: every tenant query filters by `shopId`
(equality), and a compound index can only be used from its leftmost field. `shopId` first
means each shop's data is one contiguous range in the index.

**Exception:** three `shipments` indexes (§9a) serve lookups that have no tenant yet (courier
webhooks find the shop through them) or that run for all shops (courier jobs). They are used
only by `courier.repository.ShipmentRoutingRepository`, which returns ids, never shipment data.

---

## 11. Multi-document transactions

### Where they are needed

| Operation | Documents changed together |
|-----------|----------------------------|
| **Order confirm** | order status; each item's variant stock (`RESERVE`), possibly in several products; one `stock_movements` entry per item |
| Order ship | order; stock (`DEDUCT`) per item; movements |
| Order cancel (from CONFIRMED/PACKED) | order; stock (`RELEASE`); movements; customer stats |
| Order deliver / return | order; customer stats; (return) stock `RETURN` + movements |
| Order create | order; `subscription_usage` monthly `$inc`; customer stats (and customer insert if new) |
| Restock, manual stock adjustment | product stock; one movement (`modules/INVENTORY.md` §4) |
| Shop registration | shop; default `FREE` subscription; owner user |
| Staff invitation accept | new staff user; invitation `ACCEPTED` |
| Courier status event (webhook / poll) | shipment status + event; order status, stock `DEDUCT` + movements (pickup), customer stats (delivery) (`modules/COURIER.md` §5) |

Not needed: single-document updates (product edit, customer edit, shipment booking result:
the courier call happens outside any transaction and its result is one conditional update). One document write is
always atomic in MongoDB.

### How (Spring)

- Bean `MongoTransactionManager` → `@Transactional` on the service method.
- Inside, stock checks use the conditional update from §6. If any item has
  `modifiedCount == 0`, throw `ConflictException(INSUFFICIENT_STOCK)` → the whole
  transaction rolls back, including items already reserved.

### Limitations on MongoDB (and how we handle each)

| Limitation | Effect | Our handling |
|------------|--------|--------------|
| Requires a **replica set** | A plain standalone `mongod` cannot run transactions. | Atlas clusters (including free M0) are replica sets. Tests use Testcontainers `MongoDBContainer`, which starts a single-node replica set. Local Docker Mongo must be started with `--replSet`. |
| **No lock waiting**: concurrent writes to the same document fail fast with `WriteConflict` (`TransientTransactionError`) | Two orders confirming the same variant at the same moment: one aborts. | Retry the whole transaction on `TransientTransactionError` / `UnknownTransactionCommitResult` (random pause, at most 10 s / 50 attempts). Spring's `@Transactional` does **not** retry by itself (unlike the driver's `withTransaction`), so a small retry wrapper (`common.transaction.TransactionRunner`, `modules/INVENTORY.md` §2) runs the service call again. |
| Default **60 s** max lifetime | Long transactions are aborted. | Keep transactions small: only DB writes; send emails and do slow work after commit. |
| Slower than single-document writes | Extra round-trips, more server memory. | Use only where listed above. |
| `@Transactional` works only through the Spring proxy | Calling a `@Transactional` method from the same class skips the transaction. | Transactional methods are public service methods called from controllers or other services. |
| Reads outside the transaction session don't see uncommitted writes | | Use Spring repositories/`MongoTemplate` inside the method; Spring binds them to the session automatically. |
| Total oplog entry size limit (16 MB) per transaction | | Orders have ≤ 50 items; never close to the limit. |
| Order number `$inc` on `shops` | Hot document inside transactions → constant conflicts. | Done **before** and outside the transaction (§2). |

### Why not avoid transactions entirely?

We could reserve stock item by item with conditional updates and "compensate" (undo
previous reservations) on failure. That works without transactions but is easy to get wrong
(crash in the middle leaves stock reserved forever). Atlas supports transactions, order
confirm is not high-frequency, so transactions are the simpler, safer choice.
