# SellerDesk — REST API (Phase 1, courier, returns, COD, notifications, analytics and invoice PDFs: Phase 2)

- Base path: `/api/v1`
- JSON only. Money in **poisha** (`long`). Times in ISO-8601 UTC.
- Auth: `Authorization: Bearer <accessToken>` unless marked **public**.
- **No `shopId` anywhere** in paths or bodies: the shop is always the logged-in user's shop.
- Errors: `ApiError` format (`ARCHITECTURE.md` §5). Lists: page object
  `{content, page, size, totalElements, totalPages}`; query params `page` (0-based), `size` (default 20, max 100), `sort`.
- "Auth" column: **public**, **auth** (any logged-in shop user), or a permission
  (`SECURITY.md` §3).

### Why action endpoints for order status?

`POST /orders/{id}/confirm` instead of `PATCH /orders/{id} {status}`.
Each transition has its own permission, its own body, and its own side effects (stock,
customer stats). Separate endpoints make each one easy to secure, document and test.

---

## 1. Auth

| Method | Path | Auth | Request → Response |
|--------|------|------|--------------------|
| POST | `/auth/register-shop` | public | `{ownerName, email, password, shopName, shopPhone, address?, facebookPageUrl?}` → `201 {message, email, resendAfterSeconds}`. Creates shop + SHOP_OWNER (`PENDING_VERIFICATION`) in one transaction, then emails a verification code (asynchronously; a mail failure does not fail registration). `409 EMAIL_ALREADY_REGISTERED`. |
| POST | `/auth/verify-email` | public | `{email, code}` → `200 {accessToken, expiresIn, user}` + refresh cookie. Wrong/expired code: `400 INVALID_OTP`. |
| POST | `/auth/verify-email/resend` | public | `{email}` → always `202 {message, resendAfterSeconds}`: identical for unknown, already-verified and rate-limited emails (never `429`). The code is sent in the background only if the account is `PENDING_VERIFICATION` and within the limits. |
| POST | `/auth/login` | public | `{email, password}` → `200 {accessToken, expiresIn, user}` + refresh cookie. `401 INVALID_CREDENTIALS`, `403 EMAIL_NOT_VERIFIED`, `429 LOGIN_RATE_LIMITED`. |
| POST | `/auth/password/forgot` | public | `{email}` → always `202 {message, resendAfterSeconds}`, same rules as resend (never `429`). Code sent in the background unless the account is unknown or `DISABLED`. |
| POST | `/auth/password/reset` | public | `{email, code, newPassword}` → `204`. Password rules as registration (`400 VALIDATION_FAILED`). Increments `tokenVersion` (all sessions end), activates `PENDING_VERIFICATION` users. `400 INVALID_OTP` (also for unknown/disabled emails). Log in afterwards. |
| POST | `/auth/refresh` | refresh cookie | no body → `200 {accessToken, expiresIn}` + new refresh cookie. `401 INVALID_REFRESH_TOKEN` if cookie missing/invalid/old version. `403 INVALID_ORIGIN` if `Origin` is present and not `APP_URL`. |
| POST | `/auth/logout` | auth (Bearer) | no body → `204`, deletes the cookie (`Max-Age=0`), increments `tokenVersion`: every access and refresh token of the user stops working (all devices). |
| GET | `/auth/me` | auth | → `{user, shop: {id, name, status}}`. `user` read fresh from the database. `shop` is `null` for `PLATFORM_ADMIN`. |

`user` object: `{id, name, email, phone, role, permissions[], status}`.

---

## 2. Shop

| Method | Path | Auth | Request → Response |
|--------|------|------|--------------------|
| GET | `/shop` | auth | → `ShopResponse {id, name, phone, email, address, facebookPageUrl, logoUrl, status, settings{deliveryChargeInsideDhaka, deliveryChargeOutsideDhaka, defaultLowStockThreshold, orderNumberPrefix, stalePendingHours, emailNotifications{dailySummary, settlementDifference, lowStockDigest}}}`. Any shop user may read it (the order form needs the delivery charges). |
| PUT | `/shop` | `SHOP_SETTINGS` | `{name, phone, email?, address?, facebookPageUrl?, settings{deliveryChargeInsideDhaka, deliveryChargeOutsideDhaka, defaultLowStockThreshold, orderNumberPrefix, stalePendingHours?, emailNotifications?{dailySummary?, settlementDifference?, lowStockDigest?}}}` → `ShopResponse`. Full replace: an optional field left out is cleared — except the notification settings (`stalePendingHours`, each `emailNotifications` switch): left out = unchanged. `400 VALIDATION_FAILED` with `fieldErrors`. |
| PUT | `/shop/logo` | `SHOP_SETTINGS` | multipart `file` (JPEG/PNG/WebP, ≤ 5 MB, same checks as product images) → `200 ShopResponse`. Replaces the old logo; the old file is deleted. `400 IMAGE_TYPE_NOT_ALLOWED`, `413 IMAGE_TOO_LARGE`, `502 IMAGE_UPLOAD_FAILED`. |
| DELETE | `/shop/logo` | `SHOP_SETTINGS` | → `200 ShopResponse` (`logoUrl: null`). The file is deleted. No logo: no change, still `200`. |

Only the owner has `SHOP_SETTINGS` by default; it can be granted to staff. Missing it → `403 FORBIDDEN`.

**`PUT /shop` rules** (each broken rule is one entry in `fieldErrors`, `field` as shown):

| Field | Rule |
|-------|------|
| `name` | required, 2–100 characters, trimmed |
| `phone` | required, Bangladeshi mobile: `01XXXXXXXXX`, `+8801XXXXXXXXX`, `8801XXXXXXXXX` (also `00880…`; spaces, dashes, dots, parentheses and Bangla digits allowed). Operator digit 3–9. Stored and returned as `01XXXXXXXXX`. |
| `email` | optional, valid email, ≤ 254; stored lowercase |
| `address` | optional; if given: `line` and `district` required, `zone` `INSIDE_DHAKA` / `OUTSIDE_DHAKA` |
| `facebookPageUrl` | optional, `http(s)://…`, ≤ 300 |
| `settings` | required |
| `settings.deliveryChargeInsideDhaka`, `settings.deliveryChargeOutsideDhaka` | required, poisha, `0`–`500000` (৳0–৳5,000) |
| `settings.defaultLowStockThreshold` | required, `0`–`100000` (used for variants without their own threshold) |
| `settings.stalePendingHours` | optional, `1`–`168` (default 24): a `PENDING` order older than this gets a notification (§9a) |
| `settings.emailNotifications` | optional booleans `dailySummary`, `settlementDifference`, `lowStockDigest` (all off by default): also email these to the owner (§9a) |
| `settings.orderNumberPrefix` | required, 2–6 letters or digits (`^[A-Za-z0-9]{2,6}$`), stored uppercase. Orders copy the prefix when created, so a change only affects future orders. |

Settings are cached per shop (`ShopSettingsLookup`, 10 min); `PUT /shop` evicts the shop's entry.

---

## 3. Staff

Full spec, errors and decisions: `docs/modules/STAFF.md`.

| Method | Path | Auth | Request → Response |
|--------|------|------|--------------------|
| GET | `/staff` | `STAFF_MANAGE` | `?q=&role=&status=` (`ACTIVE`/`DISABLED`/`INVITED`/`EXPIRED`) → page of `StaffRow {kind (MEMBER/INVITATION), id, name, email, role, permissions, status, lastLoginAt, invitedAt, expiresAt, lastSentAt}`. Members (incl. owner) and pending invitations in one list. Fixed order: owner, invitations (newest first), members by name. |
| GET | `/staff/permissions` | `STAFF_MANAGE` | → `{permissions: [{code, description}], roleDefaults: {MODERATOR: [...], ...}}` (for the staff edit UI) |
| GET | `/staff/{userId}` | `STAFF_MANAGE` | → `StaffResponse {id, name, email, phone, role, permissions, status, lastLoginAt, createdAt, invitedBy{id, name}}` |
| PATCH | `/staff/{userId}` | `STAFF_MANAGE` | `{role?, permissions?}` → `StaffResponse`. Role change resets permissions to defaults unless `permissions` also given. Bumps `tokenVersion`. `403 OWNER_READ_ONLY` / `CANNOT_MODIFY_SELF` / `PERMISSION_NOT_GRANTABLE`. |
| PATCH | `/staff/{userId}/status` | `STAFF_MANAGE` | `{status: ACTIVE or DISABLED}` → `StaffResponse`. Disable bumps `tokenVersion`. Not allowed on owner or self. |
| POST | `/staff/invitations` | `STAFF_MANAGE` | `{email, role (MODERATOR/PACKER/ACCOUNTANT), permissions?}` → `201 InvitationResponse`, emails a link valid 7 days. `409 ALREADY_A_MEMBER` / `ALREADY_INVITED` / `EMAIL_ALREADY_REGISTERED`. |
| POST | `/staff/invitations/{id}/resend` | `STAFF_MANAGE` | → `200 InvitationResponse`, new token (old link dies), new expiry. `429 INVITE_RESEND_TOO_SOON` / `INVITE_RESEND_LIMIT` (with `Retry-After`), `409 INVITATION_NOT_PENDING`. |
| DELETE | `/staff/invitations/{id}` | `STAFF_MANAGE` | → `204`. `409 INVITATION_NOT_PENDING`. |
| POST | `/auth/invitations/preview` | public | `{token}` → `{email, shopName, role, inviterName, expiresAt}`. `400 INVALID_INVITATION` / `INVITATION_EXPIRED`. |
| POST | `/auth/invitations/accept` | public | `{token, name, password}` → `200 {accessToken, expiresIn, user}` + refresh cookie. Creates the `ACTIVE` user. `400 INVALID_INVITATION` / `INVITATION_EXPIRED` / `VALIDATION_FAILED`, `409 EMAIL_ALREADY_REGISTERED`. |

---

## 4. Products

Full spec, errors and decisions: `docs/modules/PRODUCT.md`.

| Method | Path | Auth | Request → Response |
|--------|------|------|--------------------|
| GET | `/products` | `PRODUCT_VIEW` | `?q=` (name prefix or exact SKU) `&status=` (`ACTIVE` default / `ARCHIVED` / `ALL`) `&category=&sort=` → page of `ProductSummary {id, name, category, status, variantCount, priceRange{min, max}, totalAvailable*, coverImageUrl, updatedAt}` |
| GET | `/products/lookup` | `PRODUCT_VIEW` or `ORDER_CREATE` | → `[ProductLookupItem {productId, name, coverImageUrl, variants[{variantId, sku, name, price}]}]`: active products and variants only, no stock, no cost price. Cached per shop, evicted on every product change. For the order form. |
| GET | `/products/categories` | `PRODUCT_VIEW` | → `[{name, productCount}]` (autocomplete) |
| GET | `/products/{id}` | `PRODUCT_VIEW` | → `ProductResponse {id, name, description, category, status, images[{id, url, width, height}], variants: [{variantId, sku, name, attributes, price, costPrice**, lowStockThreshold, active, stock{onHand, reserved, available}*}], version, createdAt, updatedAt}` |
| POST | `/products` | `PRODUCT_EDIT` | `{name, description?, category?, variants: [{sku, name?, attributes?, price, costPrice?, lowStockThreshold?}]}` → `201 ProductResponse`. Stock starts at 0; opening stock is entered through Inventory. `409 SKU_ALREADY_EXISTS`. |
| PUT | `/products/{id}` | `PRODUCT_EDIT` | `{name, description?, category?, version}` → `ProductResponse`. Product fields only. |
| PATCH | `/products/{id}/status` | `PRODUCT_EDIT` | `{status: ACTIVE or ARCHIVED, version}` → `ProductResponse`. Archived products cannot be added to new orders. |
| POST | `/products/{id}/variants` | `PRODUCT_EDIT` | `{sku, name?, attributes?, price, costPrice?, lowStockThreshold?, version}` → `201 ProductResponse` |
| PATCH | `/products/{id}/variants/{variantId}` | `PRODUCT_EDIT` | `{name?, attributes?, price?, costPrice?, lowStockThreshold?, useShopDefaultThreshold?, active?, version}` → `ProductResponse`. SKU and stock cannot be changed. `useShopDefaultThreshold: true` removes the variant's own threshold (the shop's `defaultLowStockThreshold` applies again); together with `lowStockThreshold` → `400`. |
| POST | `/products/{id}/images` | `PRODUCT_EDIT` | multipart `file` (JPEG/PNG/WebP, ≤ 5 MB, ≤ 8 per product) → `201 ProductResponse`. `400 IMAGE_TYPE_NOT_ALLOWED`, `413 IMAGE_TOO_LARGE`, `409 IMAGE_LIMIT_REACHED`, `502 IMAGE_UPLOAD_FAILED`. |
| DELETE | `/products/{id}/images/{imageId}` | `PRODUCT_EDIT` | → `ProductResponse`. File deleted from Cloudinary. |
| PUT | `/products/{id}/images/order` | `PRODUCT_EDIT` | `{imageIds[], version}` → `ProductResponse`. First image = cover. |
| DELETE | `/products/{id}` | `PRODUCT_EDIT` | → `204`. Only for products never used by an order or stock movement, else `409 PRODUCT_IN_USE` (archive instead). |

`*` only with `STOCK_VIEW`. `**` only with `PRODUCT_EDIT` or `REPORT_VIEW`. `version` is the
value the client loaded; a mismatch gives `409 CONCURRENT_MODIFICATION`.

Product endpoints never accept stock fields. All stock changes, including opening stock, go
through Inventory.

---

## 5. Inventory

Full design: `modules/INVENTORY.md`. Order-driven stock changes (reserve, release, deduct,
return) have no endpoint; they happen inside order status changes.

| Method | Path | Auth | Request → Response |
|--------|------|------|--------------------|
| GET | `/inventory` | `STOCK_VIEW` | `?q=&stockStatus=ALL\|LOW\|OUT\|LOW_OR_OUT&includeInactive=false&sort=name,asc\|available,asc&page=&size=` → page of `StockRow {productId, productName, coverImageUrl, productStatus, variantId, sku, variantName, active, onHand, reserved, available, lowStockThreshold (effective), thresholdSource: VARIANT\|SHOP, stockStatus: IN_STOCK\|LOW\|OUT}` (one row per variant) |
| GET | `/inventory/low-stock` | `STOCK_VIEW` | `?page=&size=` → page of `StockRow`: `LOW` or `OUT`, active only, lowest `available` first |
| GET | `/inventory/variants/{variantId}` | `STOCK_VIEW` | → `{row: StockRow, recentMovements: [MovementResponse] (last 10)}` |
| POST | `/inventory/variants/{variantId}/restock` | `STOCK_ADJUST` | `{quantity (1–100000), note?, requestId (UUID)}` → `201 {movement, stock{onHand, reserved, available}}`. First stock-in of a variant is recorded as `INITIAL`, later ones as `RESTOCK`. `409 STOCK_LIMIT_EXCEEDED` above 1,000,000 on hand. |
| POST | `/inventory/variants/{variantId}/adjustments` | `STOCK_ADJUST` | `{quantityChange (≠0, −100000…100000), reasonCode (DAMAGED\|LOST\|FOUND\|COUNT_CORRECTION\|OTHER), note? (≤200, required for OTHER), requestId (UUID)}` → `201 {movement, stock}`. `409 INSUFFICIENT_STOCK` if a decrease would make `available < 0` (reserved units cannot be removed). |
| GET | `/inventory/movements` | `STOCK_VIEW` | `?variantId=&productId=&type=&reasonCode=&orderId=&returnId=&from=&to=&page=&size=` → page of `MovementResponse {id, productId, variantId, sku, variantName, type, onHandDelta, reservedDelta, onHandAfter, reservedAfter, availableAfter, reasonCode, note, orderId, orderNumber, returnId, createdBy{id, name}, createdAt}`, newest first. `returnId` is set on `RETURN` movements (§8a). |

A repeated `requestId` returns the first result without applying the change again; the same
`requestId` with a different change → `409 REQUEST_ID_REUSED`. Another shop's `variantId` (or a
malformed one) → `404 NOT_FOUND`; an id filter of another shop on `/movements` → empty page.

The threshold is the variant's own `lowStockThreshold`, else the shop's
`settings.defaultLowStockThreshold`. `stockStatus`: `OUT` if `available ≤ 0`, `LOW` if
`0 < available ≤ threshold`, else `IN_STOCK`.

Errors: `400 VALIDATION_FAILED` (`fieldErrors`: `quantity`, `quantityChange`, `reasonCode`,
`note`, `requestId`, query parameters), `400 MALFORMED_REQUEST` (decimal quantity, unknown
`reasonCode`), `403 FORBIDDEN` (`STOCK_VIEW` / `STOCK_ADJUST` missing), `404 NOT_FOUND`,
`409 INSUFFICIENT_STOCK` (message names SKU, requested and available), `409 STOCK_LIMIT_EXCEEDED`
(more than 1,000,000 on hand), `409 REQUEST_ID_REUSED`.

---

## 6. Customers

Full design: `modules/CUSTOMER.md`. Phones in any accepted Bangladeshi format (`01…`, `+880…`,
`880…`, `00880…`, separators, Bangla digits); always stored and returned as `01XXXXXXXXX`.

| Method | Path | Auth | Request → Response |
|--------|------|------|--------------------|
| GET | `/customers` | `CUSTOMER_VIEW` | `?q=&tag=&status=ACTIVE\|ARCHIVED\|ALL&sort=createdAt,desc\|name,asc\|lastOrderAt,desc&page=&size=` → page of `CustomerSummary {id, name, phone, altPhone, defaultAddress{district, area, zone}, tags, status, stats, createdAt}`. `q`: digits (3+) match the start of the phone or alt phone, 4+ digits also the end ("…5678"); text matches the start of the name. |
| GET | `/customers/tags` | `CUSTOMER_VIEW` | → `[{name, customerCount}]` (active customers) |
| GET | `/customers/lookup` | `CUSTOMER_VIEW` or `ORDER_CREATE` | `?phone=` → `CustomerResponse` (also when archived) or `404 NOT_FOUND`. Exact match on the main phone only. Invalid phone → `400`. Used on the order form. |
| POST | `/customers` | `CUSTOMER_EDIT` | `{name, phone, altPhone?, facebookProfileUrl?, note?, tags? (≤10, ≤30 chars), addresses? (≤5, AddressRequest)}` → `201 CustomerResponse`. `409 PHONE_ALREADY_EXISTS` (also for an archived customer's phone). |
| GET | `/customers/{id}` | `CUSTOMER_VIEW` | → `CustomerResponse {id, name, phone, altPhone, facebookProfileUrl, addresses[{addressId, label, line, area, district, zone, note, isDefault}], note, tags, status, stats{totalOrders, deliveredOrders, returnedOrders, cancelledOrders, totalSpent, lastOrderAt}, version, createdAt, updatedAt}` |
| PUT | `/customers/{id}` | `CUSTOMER_EDIT` | `{name, phone, altPhone?, facebookProfileUrl?, note?, tags?, version}` → `CustomerResponse`. Profile only; optional fields left out are cleared. `409 PHONE_ALREADY_EXISTS` / `CONCURRENT_MODIFICATION`. |
| PATCH | `/customers/{id}/status` | `CUSTOMER_EDIT` | `{status: ACTIVE\|ARCHIVED, version}` → `CustomerResponse` (archive / restore) |
| POST | `/customers/{id}/addresses` | `CUSTOMER_EDIT` | `AddressRequest {label?, line, area?, district, zone, note?, isDefault?}` → `201 CustomerResponse`. `409 ADDRESS_LIMIT_REACHED` (5). |
| PUT | `/customers/{id}/addresses/{addressId}` | `CUSTOMER_EDIT` | `AddressRequest` → `CustomerResponse` |
| DELETE | `/customers/{id}/addresses/{addressId}` | `CUSTOMER_EDIT` | → `CustomerResponse`; the oldest remaining address becomes default if needed |
| GET | `/customers/{id}/orders` | `CUSTOMER_VIEW` + `ORDER_VIEW` | → page of `OrderSummary` (built with the Order module) |
| GET | `/customers/{id}/risk` | `CUSTOMER_VIEW` | → `RiskResponse {score, level (LOW\|MEDIUM\|HIGH), reasons[{code, weight, text}], flag (NONE\|REQUIRE_ADVANCE\|BLOCKED), computedAt}` (Phase 3, `modules/RISK.md`) |
| PUT | `/customers/{id}/risk-flag` | `SHOP_OWNER` role | `{flag: NONE\|REQUIRE_ADVANCE\|BLOCKED, reason?}` → `CustomerResponse` (with `riskFlag`). Audited |
| POST | `/risk/preview` | `ORDER_CREATE` | `{customerId?, phone?, codAmount, advancePaid}` (one of `customerId`/`phone`) → `RiskResponse`. Unknown phone scores as new customer |

No delete in Phase 1 (orders reference customers): archive instead. `isDefault: true` moves the
default mark; `false` keeps the current default. Address changes and order counters do not change
`version`. `stats` is never accepted from the client; `totalSpent` is in poisha.

Errors: `400 VALIDATION_FAILED` (`fieldErrors`: `name`, `phone`, `altPhone` (also when equal to
`phone`), `facebookProfileUrl`, `tags[i]`, `addresses[i].line`/`district`/`zone`, `version`,
query parameters), `403 FORBIDDEN`, `404 NOT_FOUND` (unknown, malformed or other shop's customer
or address id), `409 PHONE_ALREADY_EXISTS` (`fieldErrors[phone]`), `409 ADDRESS_LIMIT_REACHED`,
`409 CONCURRENT_MODIFICATION`.

---

## 7. Orders

Full design: `modules/ORDER.md`. Money in poisha; the server computes every total.

**Built:** `POST /orders`, `GET /orders` (list), `GET /orders/{id}`, `PUT /orders/{id}`, the six
status actions (`confirm`, `pack`, `ship`, `deliver`, `return`, `cancel`), `POST /orders/bulk-status`
and `GET /orders/{id}/timeline`. **Not built yet:** `PATCH /orders/{id}/details`,
`GET /customers/{id}/orders`.

The body of `confirm`, `pack`, `ship` and `deliver` is optional (`note` ≤ 500). `cancel` and
`return` need a `reason` (1–500).

| Method | Path | Auth | Request → Response |
|--------|------|------|--------------------|
| POST | `/orders` | `ORDER_CREATE` | `CreateOrderRequest` (below) → `201 OrderResponse` (`PENDING`). Same `requestId` again → `200` with the existing order; with a different body → `409 REQUEST_ID_REUSED`. Enforces customer `riskFlag`: `409 RISK_ADVANCE_REQUIRED` / `409 RISK_CUSTOMER_BLOCKED` |
| GET | `/orders` | `ORDER_VIEW` | `?status=` (repeatable) `&source=&from=&to=` (Asia/Dhaka dates, inclusive) `&q=` (order number `SD-1042` / `1042`, or full phone) `&sort=createdAt,desc\|createdAt,asc&page=&size=` → page of `OrderSummary {id, orderNumber, status, source, customerId, customerName, customerPhone, district, zone, itemCount (units), total, codAmount, createdAt}`. Sorted by `createdAt` then `_id` (stable paging). Unknown `status`/`source`/`sort`, a bad date, `from` after `to`, or a `q` that is neither an order number nor a phone → `400 VALIDATION_FAILED`. |
| GET | `/orders/{id}` | `ORDER_VIEW` | → `OrderResponse` (customer snapshot, items, money fields, shipping, reasons, statusHistory, `allowedActions`, createdBy, version) |
| PUT | `/orders/{id}` | `ORDER_EDIT` | `{customerName?, deliveryAddress, items, deliveryCharge?, discount?, advancePaid?, source, note?, version}` → `OrderResponse`. **`PENDING` only**, full replace; the customer cannot change. Else `409 ORDER_NOT_EDITABLE`; stale `version` → `409 CONCURRENT_MODIFICATION`. |
| PATCH | `/orders/{id}/details` | `ORDER_EDIT` | `{deliveryAddress?, note?, version}` → `OrderResponse`. `PENDING` / `CONFIRMED` / `PACKED`: address and note; `SHIPPED`: note only. Money does not change. |
| POST | `/orders/{id}/confirm` | `ORDER_CONFIRM` | `{note?}` → `OrderResponse`. Reserves stock in one transaction: all items or none. `409 INSUFFICIENT_STOCK` with one `fieldErrors` entry per short item (`items[i].quantity`, `"SKU: requested 3, available 1"`). |
| POST | `/orders/{id}/pack` | `ORDER_FULFILL` | `{note?}` → `OrderResponse` |
| POST | `/orders/{id}/ship` | `ORDER_FULFILL` | `{courierName?, trackingId?, note?}` → `OrderResponse`. Stock `DEDUCT`. |
| POST | `/orders/{id}/deliver` | `ORDER_CLOSE` | `{note?}` → `OrderResponse`. Updates customer stats. |
| POST | `/orders/{id}/return` | `ORDER_CLOSE` | `{reason, items?: [{variantId, restock}]}` → `OrderResponse`. From `SHIPPED` only. Items left out are restocked; only restocked items get a `RETURN` movement. One-step shortcut: stores a `RECEIVED` return of every unit through the Returns module (§8a), so it can never restock units that `/returns` already handles. Already `RETURNED` → `200`, nothing changes (also when a courier return is still `EXPECTED`: receive that one instead). |
| POST | `/orders/{id}/cancel` | `ORDER_CANCEL` | `{reason}` → `OrderResponse`. From `PENDING`, `CONFIRMED`, `PACKED`; releases reserved stock. |
| POST | `/orders/bulk-status` | permission of `action` | `{action: CONFIRM\|PACK\|SHIP\|DELIVER\|CANCEL, orderIds (1–50), note?, reason? (CANCEL), courierName?}` → `200 {action, succeeded, failed, results[{orderId, orderNumber?, ok, status?, errorCode?, message?}]}`. One transaction per order, one after the other; failures do not stop the others. Already in the target status → `ok: true`. Unknown id or another shop's order → `errorCode: NOT_FOUND`. Missing the action's permission → `403` for the whole request. Duplicate ids, `RETURN`, or `CANCEL` without `reason` → `400`. |
| GET | `/orders/{id}/timeline` | `ORDER_VIEW` | → `[{type: STATUS\|EDIT, at, by{id, name}, from?, to?, note?, fields?, summary?}]`, oldest first |

Transitions not in the status table (`SCHEMA.md` §9) → `409 INVALID_STATUS_TRANSITION`. A
transition to the status the order already has → `200`, nothing changes.

`OrderResponse`: `{id, orderNumber, status, source, customer{id, name, phone, address}, items[{productId,
variantId, sku, productName, variantName, unitPrice, quantity, lineTotal, returnedRestocked, returnableQuantity,
available*, unitCost*}], ..., riskSnapshot?{score, level, reasons[{code, weight}], flag, rulesVersion}, ...}`
subtotal, discount, deliveryCharge, total, advancePaid, codAmount, note, shipping{courierName, trackingId},
cancelReason, returnReason, statusHistory[{from, to, at, by{id, name}, note}], allowedActions, createdBy{id,
name}, version, createdAt, updatedAt}`. `*` `available` (live stock) only with `STOCK_VIEW` and only while
`PENDING`. `allowedActions` lists the actions possible from the current status for which the user has the
permission.

### Create order request

```json
{
  "requestId": "3f0c...-uuid",           // required, one per form
  "customerId": "6745...",               // either customerId ...
  "customer": {                          // ... or customer (find-or-create by phone)
    "name": "Rahim", "phone": "01712345678",
    "address": { "line": "House 5, Road 3", "area": "Mirpur", "district": "Dhaka", "zone": "INSIDE_DHAKA" }
  },
  "deliveryAddress": { ... },            // optional; default = inline address, else customer's default address
  "items": [
    { "variantId": "6746...", "quantity": 2, "unitPrice": 45000 }   // unitPrice optional, default = variant price
  ],
  "deliveryCharge": 6000,                // optional; default from shop settings by zone
  "discount": 0,
  "advancePaid": 0,
  "source": "MESSENGER",                 // FACEBOOK | MESSENGER | WHATSAPP | PHONE | OTHER
  "note": "Call before delivery"
}
```

Server computes `subtotal`, `total`, `codAmount`, item snapshots and `orderNumber`.
The client never sends totals. Inline customer creation is allowed with `ORDER_CREATE`
alone. Archived products and inactive variants → `409 VARIANT_NOT_ORDERABLE`. Stock is
**not** checked at create: it is reserved at confirm. The response shows current `available`
per item (with `STOCK_VIEW`) so the moderator sees shortages early.

Errors: `400 VALIDATION_FAILED`, `400 MALFORMED_REQUEST`, `403 FORBIDDEN`, `404 NOT_FOUND`
(unknown or other shop's order, customer or variant), `409 VARIANT_NOT_ORDERABLE`,
`INVALID_STATUS_TRANSITION`, `ORDER_NOT_EDITABLE`, `INSUFFICIENT_STOCK`,
`CONCURRENT_MODIFICATION`, `REQUEST_ID_REUSED`, `SHIPMENT_ACTIVE` (`ship` / `cancel` while the order is
booked with a courier, §8).

---

## 7a. Invoice and packing slip PDFs

Full design: `modules/INVOICE.md`. Permission **`ORDER_VIEW`**. Generated on request from the
order snapshot, never stored; nothing changes on the server. A4, English labels, Bangla text
(names, addresses, products) in the bundled Noto fonts, money as taka from poisha (`৳1,250.50`),
dates in Asia/Dhaka.

| Method | Path | Request → Response |
|--------|------|--------------------|
| GET | `/orders/{id}/invoice` | `?download=true` optional → `200 application/pdf`: shop header, customer, items, subtotal / discount / delivery / total / advance / to pay on delivery |
| GET | `/orders/{id}/packing-slip` | `?download=true` optional → `200 application/pdf`: items, SKUs, quantities, tick boxes, delivery address; **no money at all**, no internal note |
| POST | `/orders/documents` | `{type: INVOICE \| PACKING_SLIP, orderIds: [1–50 unique ids]}` → `200 application/pdf`, one document per order in the given order, each starting on a new page |

Cancelled and returned orders print with a "CANCELLED" / "RETURNED" mark.

**Headers:** `Content-Type: application/pdf`; `Content-Disposition: inline; filename="invoice-SD-1042.pdf"`
(`attachment` with `?download=true`; bulk is always `attachment; filename="invoices-2026-11-30-1405.pdf"`
or `packing-slips-…`); `Content-Length`; `Cache-Control: no-store` (the file holds a phone and an address).

**Errors** are the usual JSON `ApiError` with `Content-Type: application/json`, also when the
request accepts only `application/pdf` (the frontend sends `Accept: application/pdf,
application/json` with `responseType: 'blob'` and parses an error blob as JSON):
`400 VALIDATION_FAILED` (0 or > 50 ids, a duplicate id: `fieldErrors[orderIds[i]]`, missing
`type`), `400 MALFORMED_REQUEST` (unknown `type`), `403 FORBIDDEN` (no `ORDER_VIEW`;
`PLATFORM_ADMIN`), `404 NOT_FOUND` (unknown, malformed or another shop's order; in bulk
`fieldErrors[orderIds[i]]` names each one and no PDF is sent), `503 PDF_BUSY` (more than 4 PDFs
being generated on the server: try again in a moment).

---

## 8. Shipments (courier)

Full design: `modules/COURIER.md`. Phase 2 has one courier, `MOCK` (a pretend courier for dev and
tests; off in prod). Money in poisha.

**Rules.** Only `PACKED` orders can be sent. Booking does **not** ship the order: it stays
`PACKED` until the courier reports the pickup, then it becomes `SHIPPED` (stock `DEDUCT`).
Courier `DELIVERED` delivers the order; courier `RETURNED` creates an `EXPECTED` return (§8a) and
the order becomes `RETURNED`; stock comes back when staff receive the return. While an order has an active shipment
(`BOOKING`, `CREATED`, `PICKED_UP`, `IN_TRANSIT`), `POST /orders/{id}/ship` and `/cancel` (also in
bulk) answer `409 SHIPMENT_ACTIVE`.

| Method | Path | Auth | Request → Response |
|--------|------|------|--------------------|
| POST | `/orders/{id}/shipment` | `ORDER_FULFILL` | `{provider: MOCK, note? (≤200)}` → `201 ShipmentResponse` (`CREATED`), or `202` (`BOOKING`: the courier did not answer; SellerDesk retries automatically with the same reference, so no second parcel), or `200` (already booked with this courier). `409 ORDER_NOT_PACKED`, `409 SHIPMENT_ALREADY_ACTIVE` (booked with another courier), `409 COURIER_REJECTED` (the courier refused; `fieldErrors` where known, e.g. `recipient.phone`; the shipment is `FAILED` and the order can be sent again), `400 COURIER_NOT_AVAILABLE`. |
| GET | `/orders/{id}/shipments` | `ORDER_VIEW` | → `[ShipmentSummary]`, every booking attempt, newest first |
| GET | `/shipments` | `ORDER_VIEW` | `?status=&provider=&page=&size=` → page of `ShipmentSummary`, newest change first (e.g. `status=RETURNED` for the "Returned by courier" tab). Unknown value → `400`. |
| GET | `/shipments/{id}` | `ORDER_VIEW` | → `ShipmentResponse` |
| POST | `/shipments/{id}/track` | `ORDER_VIEW` | no body → `ShipmentResponse`. Asks the courier (at most once a minute per shipment) and applies the answer like a webhook, which may move the order. `503 COURIER_UNAVAILABLE` → nothing changed. |
| POST | `/shipments/{id}/cancel` | `ORDER_FULFILL` | `{reason (1–500)}` → `ShipmentResponse` (`CANCELLED`). Only `BOOKING` / `CREATED`, else `409 SHIPMENT_NOT_CANCELLABLE`. Again on a cancelled shipment → `200`. The order stays `PACKED`. `503 COURIER_UNAVAILABLE` → nothing changed. |
| POST | `/shipments/bulk` | `ORDER_FULFILL` | `{provider, orderIds (1–20, unique)}` → `200 {provider, succeeded, failed, results[{orderId, orderNumber?, ok, shipmentId?, status?, errorCode?, message?}]}`. One order after the other, like the single send; `BOOKING` counts as ok; another shop's or unknown id → `NOT_FOUND`. |
| POST | `/webhooks/courier/{provider}` | **public, signed** | Called by the courier (below) → `200 {result: PROCESSED\|DUPLICATE\|IGNORED}`. `401 INVALID_SIGNATURE`, `404 NOT_FOUND` (unknown courier or consignment: the courier retries later), `400 MALFORMED_REQUEST`, `413 PAYLOAD_TOO_LARGE` (> 64 KB). |

`ShipmentResponse`: `{id, orderId, orderNumber, provider, consignmentId, trackingCode, status (BOOKING |
CREATED | PICKED_UP | IN_TRANSIT | DELIVERED | RETURNED | CANCELLED | FAILED), codAmount, collectedAmount,
codMismatch, courierFee, courierCharge, codFee, returnFee, expectedPayout, settlementId, recipient{name, phone,
address}, note, failureReason, needsManualCheck,
cancelReason, events[{at, source (USER|SYSTEM|WEBHOOK|POLL), status, providerStatus, ignored, note}],
allowedActions (TRACK, CANCEL), createdBy{id, name}, createdAt, updatedAt}`. `needsManualCheck = true`:
SellerDesk gave up after repeated timeouts and does not know whether the courier has the parcel; check
the courier's panel before sending again. `codMismatch = true`: the courier collected a different
amount than `codAmount`. COD money (§8b): `courierCharge` and `codFee` (on delivery), `returnFee` (on
return), `expectedPayout` (signed); `courierFee` is kept for older clients (the delivery charge, or the
return fee for a returned parcel).

`ShipmentSummary`: `{id, orderId, orderNumber, provider, consignmentId, trackingCode, status, codAmount,
collectedAmount, codMismatch, failureReason, needsManualCheck, createdAt, updatedAt}`.

### Webhook (mock courier)

```
POST /api/v1/webhooks/courier/mock
X-SD-Timestamp: 1764320000
X-SD-Signature: sha256=<hex(HMAC_SHA256(COURIER_WEBHOOK_SECRET, timestamp + "." + rawBody))>

{"eventId": "e-123", "consignmentId": "MOCK-0123456789", "merchantRef": "<shipment id>",
 "status": "booked|picked_up|in_transit|location_update|delivered|returned|cancelled",
 "time": "2026-11-28T10:00:00Z", "collectedAmount": 96000, "courierCharge": 6000, "codFee": 960,
 "returnFee": 6000, "note": "..."}
```

Fees in poisha: `collectedAmount`, `courierCharge`, `codFee` on `delivered`; `returnFee` on `returned`.
An older single `courierFee` is still read (as the delivery charge on `delivered`, the return fee on
`returned`).

```
```

- No token. The signature is checked before anything else; a timestamp more than 5 minutes off is
  refused (no replays). Every signature problem gives the same `401`.
- The shop is taken from the stored shipment (found by `consignmentId`, else `merchantRef`). A
  `shopId` or `orderId` in the body is ignored.
- Idempotent: the same event again (same `eventId`, or same consignment + status + time) →
  `DUPLICATE`, nothing changes.
- A status jump that is not allowed (e.g. `delivered` → `in_transit`) → `IGNORED`: stored as an
  ignored event, nothing else changes.

---

## 8a. Returns

Full design: `modules/RETURNS.md`. Money in poisha. Status `EXPECTED → RECEIVED → CLOSED` (or
`EXPECTED → CLOSED` with notes when the parcel never arrived).

**Rules.** A return is created automatically when the courier reports a shipment `RETURNED`
(source `COURIER`, kind `RTO`, all remaining units, reason `CUSTOMER_REFUSED`), or by staff for a
`DELIVERED` order (kind `AFTER_DELIVERY`) or a `SHIPPED` order without an active shipment (kind
`RTO`). A `SHIPPED` order becomes `RETURNED` when its return is created. Stock moves only when the
return is **received**, and only for restockable units (`RETURN` movement with `returnId`);
damaged and missing units are recorded, never restocked. All returns of an order together can
never exceed what was ordered (`items[].returnableQuantity` on the order).

| Method | Path | Auth | Request → Response |
|--------|------|------|--------------------|
| GET | `/returns` | `RETURN_VIEW` | `?status=&reason=&kind=&source=&from=&to=&q=&page=&size=` → page of `ReturnSummary {id, orderId, orderNumber, customerName, customerPhone, kind, source, status, reason, units, returnShippingLoss, createdAt, receivedAt}`, newest first. `status` repeatable; `from`/`to` Dhaka days, inclusive; `q` order number (`SD-1042`, `1042`) or phone. |
| GET | `/returns/{id}` | `RETURN_VIEW` | → `ReturnResponse` |
| GET | `/orders/{id}/returns` | `RETURN_VIEW` + `ORDER_VIEW` | → `[ReturnSummary]`, newest first |
| POST | `/orders/{id}/returns` | `RETURN_MANAGE` | `{requestId (UUID), reason (CUSTOMER_REFUSED\|UNREACHABLE\|WRONG_ITEM\|DAMAGED\|OTHER), items: [{variantId, quantity (1–999)}] (1–50, unique), notes? (≤1000, required for OTHER), returnShippingLoss? (0–500000)}` → `201 ReturnResponse` (`EXPECTED`). Repeat `requestId` → `200` with the first return. |
| POST | `/returns/{id}/receive` | `RETURN_MANAGE` | `{items: [{variantId, restockable, damaged}] (every item exactly once), notes?, returnShippingLoss?}` → `ReturnResponse` (`RECEIVED`). `missing = expected − restockable − damaged`. Already `RECEIVED` → `200`, nothing changes. |
| POST | `/returns/{id}/close` | `RETURN_MANAGE` | `{returnShippingLoss?, notes?}` → `ReturnResponse` (`CLOSED`). The loss must be known (here or before). From `EXPECTED`, `notes` is required. Already `CLOSED` → `200`. |
| PATCH | `/returns/{id}` | `RETURN_MANAGE` | `{reason?, notes?, returnShippingLoss?, version}` → `ReturnResponse`. Only sent fields change; `notes: ""` clears. Not when `CLOSED`. |

`ReturnResponse`: `{id, orderId, orderNumber, customer{id, name, phone}, shipmentId, kind, source, status,
reason, items[{productId, variantId, sku, productName, variantName, unitPrice, expectedQuantity,
restockableQuantity, damagedQuantity, missingQuantity}], returnShippingLoss, damagedValue, notes,
allowedActions [RECEIVE, CLOSE, EDIT], createdBy{id, name}, receivedBy?, receivedAt?, closedBy?, closedAt?,
version, createdAt, updatedAt}`. The condition counts are `null` until received.

Errors: `400 VALIDATION_FAILED` (sizes, `OTHER` without notes, duplicate variant, receive line missing /
listed twice / more than expected, close from `EXPECTED` without notes, bad query values), `400
MALFORMED_REQUEST` (unknown enum, decimals), `403 FORBIDDEN`, `404 NOT_FOUND` (return or order unknown or
of another shop; variant not in the order, with `fieldErrors[items[i].variantId]`), `409
ORDER_NOT_RETURNABLE` (order not `SHIPPED` / `DELIVERED`), `409 RETURN_QUANTITY_EXCEEDED` (`fieldErrors`,
e.g. `"TSHIRT-M: ordered 3, already returned 2, requested 2"`), `409 SHIPMENT_ACTIVE` (the courier still
has the parcel), `409 INVALID_RETURN_STATUS`, `409 RETURN_LOSS_REQUIRED`, `409 CONCURRENT_MODIFICATION`
(stale `version`), `409 REQUEST_ID_REUSED`, `409 STOCK_LIMIT_EXCEEDED`.

---

## 8b. COD reconciliation

Full design: `modules/COD.md`. Money in integer poisha (a decimal → `400 MALFORMED_REQUEST`). Every
total is computed by the server; `difference`, `status` and totals in a body are ignored.

**Payout per finished courier shipment.** Delivered: `expectedPayout = collectedAmount − courierCharge −
codFee` (no `collectedAmount` reported → `codAmount`). Returned: `expectedPayout = −returnFee`. With all
needed fees known the shipment is *unsettled* and can go into a settlement; otherwise it is listed under
*missing fees*. A shipment is in at most one settlement; once in one, its amounts are locked.

**Settlement status.** `PENDING` (no payment), `PARTIAL` (received < expected), `SETTLED` (received ≥
expected; more shows as a positive `difference`), `DISPUTED` (set by a person, resolvable; payments still
allowed), `VOID` (undone, only `PENDING` without payments; its shipments become unsettled again).
`difference = receivedAmount − expectedAmount` (negative = the courier paid less).

| Method | Path | Auth | Request → Response |
|--------|------|------|--------------------|
| GET | `/cod/shipments/unsettled` | `COD_VIEW` | `?provider=&outcome=DELIVERED\|RETURNED&from=&to=&page=&size= (≤500)` → page of `CodShipment {shipmentId, orderId, orderNumber, trackingCode, provider, outcome, codAmount, collectedAmount, codMismatch, courierCharge, codFee, returnFee, expectedPayout, finishedAt, settlementId}`, oldest first. `from`/`to`: Dhaka days on `finishedAt`. |
| GET | `/cod/shipments/missing-fees` | `COD_VIEW` | `?provider=&page=&size=` → page of `CodShipment` (`expectedPayout: null`) |
| PATCH | `/cod/shipments/{id}/fees` | `COD_MANAGE` | `{collectedAmount?, courierCharge?, codFee?, returnFee?}` (each `0`–`100000000`, at least one) → `CodShipment`. Only delivered / returned shipments in no settlement: `409 SHIPMENT_LOCKED`, `409 SHIPMENT_NOT_SETTLEABLE`. |
| POST | `/cod/settlements` | `COD_MANAGE` | `{requestId (UUID), provider, shipmentIds (1–500, unique), providerReference? (≤100), periodFrom?, periodTo? (YYYY-MM-DD), notes? (≤1000)}` → `201 Settlement` (`PENDING`, number `STL-n`). Repeat `requestId` → `200`. The total must be positive (`409 SETTLEMENT_NOT_POSITIVE`). |
| GET | `/cod/settlements` | `COD_VIEW` | `?status=&provider=&from=&to=&page=&size=` → page of `SettlementSummary {id, number, provider, periodFrom, periodTo, itemCount, expectedAmount, receivedAmount, difference, status, createdAt}`, newest first |
| GET | `/cod/settlements/{id}` | `COD_VIEW` | → `Settlement` |
| POST | `/cod/settlements/{id}/payments` | `COD_MANAGE` | `{requestId (UUID), amount (1–1000000000), receivedAt (ISO instant, not in the future), method (BANK\|BKASH\|NAGAD\|CASH\|OTHER), reference? (≤100)}` → `Settlement`. Only `PENDING` / `PARTIAL` / `DISPUTED` (`409 SETTLEMENT_CLOSED`). Repeat `requestId` → recorded once. Max 20 payments. |
| POST | `/cod/settlements/{id}/dispute` | `COD_MANAGE` | `{reason (1–500)}` → `Settlement` (`DISPUTED`). From `PENDING` / `PARTIAL` / `SETTLED`. |
| POST | `/cod/settlements/{id}/resolve` | `COD_MANAGE` | `{note?}` → `Settlement` (status from the amounts). Only `DISPUTED`. |
| POST | `/cod/settlements/{id}/void` | `COD_MANAGE` | `{reason (1–500)}` → `Settlement` (`VOID`). Only `PENDING` without payments. |
| GET | `/cod/summary` | `COD_VIEW` | → `[{provider, unsettledCount, unsettledExpected, openSettlementCount, openSettlementShortfall, outstanding}]` |

`Settlement`: `{id, number ("STL-12"), provider, periodFrom, periodTo, providerReference, items[{shipmentId,
orderId, orderNumber, trackingCode, outcome, codAmount, collectedAmount, courierCharge, codFee, returnFee,
expectedPayout, finishedAt}], expectedAmount, receivedAmount, difference, status, disputeReason, voidReason,
notes, payments[{amount, receivedAt, method, reference, recordedBy{id, name}, recordedAt}], allowedActions
[RECORD_PAYMENT, DISPUTE, RESOLVE, VOID], createdBy{id, name}, receivedAt (latest payment), version,
createdAt, updatedAt}`. `items` of a `VOID` settlement are the ones it held.

Errors: `400 VALIDATION_FAILED`, `400 MALFORMED_REQUEST`, `403 FORBIDDEN`, `404 NOT_FOUND` (settlement or
shipment unknown or of another shop; for create `fieldErrors[shipmentIds[i]]`), `409
SHIPMENT_NOT_SETTLEABLE` (in a settlement, fees missing, other courier; `fieldErrors` per id), `409
SHIPMENT_ALREADY_SETTLED` (a parallel settlement was faster), `409 SETTLEMENT_NOT_POSITIVE`, `409
SETTLEMENT_CLOSED`, `409 SHIPMENT_LOCKED`, `409 INVALID_SETTLEMENT_STATUS`, `409 CONCURRENT_MODIFICATION`,
`409 REQUEST_ID_REUSED`.

---

## 9a. Notifications

Full design: `modules/NOTIFICATIONS.md`. In-app alerts; any logged-in shop user, but the list only
contains types whose permission the user has. Read state is per user. Notifications expire after 90 days.

| Type | Needs | `link.kind` | When |
|------|-------|-------------|------|
| `LOW_STOCK` | `STOCK_VIEW` | `VARIANT` | job every 30 min: a variant dropped to low / out (once per episode; a restock starts a new one) |
| `STALE_PENDING_ORDER` | `ORDER_VIEW` | `ORDER` | job every hour: `PENDING` longer than `settings.stalePendingHours` (once per order, up to 7 days old) |
| `RETURN_RECEIVED` | `RETURN_VIEW` | `RETURN` | a return was received |
| `SETTLEMENT_DIFFERENCE` | `COD_VIEW` | `SETTLEMENT` | a courier payment left a difference ≠ 0 |
| `DAILY_SUMMARY` | `REPORT_VIEW` | `DASHBOARD` | 08:00 Asia/Dhaka, about yesterday |

| Method | Path | Auth | Request → Response |
|--------|------|------|--------------------|
| GET | `/notifications` | auth | `?unread=false&page=0&size=20 (≤50)` → page of `NotificationResponse {id, type, severity (INFO\|WARNING), title, message, link{kind, id}, read, createdAt}`, newest first |
| GET | `/notifications/unread-count` | auth | → `{count}` (capped at 99) |
| POST | `/notifications/{id}/read` | auth | → `NotificationResponse` (`read: true`). Idempotent. Unknown, another shop's, or a type the user may not see → `404 NOT_FOUND` |
| POST | `/notifications/read-all` | auth | → `{updated}`: every visible notification read for this user |

`PLATFORM_ADMIN` → `403` (no shop). The frontend polls `unread-count` (about every 60 s while visible).

Email (opt-in per shop, `settings.emailNotifications`, to the owner's login email): daily summary,
settlement difference, and one low-stock digest per sweep. Sent in the background; a mail failure
never fails anything (recorded on the notification, no retry).

---

## 9b. Analytics

Full design: `modules/ANALYTICS.md`. All `GET`, permission **`ANALYTICS_VIEW`** (owner and
accountant by default). Read-only. Money in integer poisha; rates in basis points (10000 = 100 %),
`null` when there is nothing to divide by. Results are cached per shop for 2 minutes
(`computedAt` says when).

**Range**: `from`, `to` are Dhaka days `YYYY-MM-DD`, both inclusive, both or neither (neither = the
last 30 days including today). `from ≤ to`, `to` not in the future, at most 366 days;
`granularity=day` at most 92 days. Day / week / month boundaries are Asia/Dhaka; weeks start on
Saturday. Any violation → `400 VALIDATION_FAILED` with the field.

| Path | Query | Response |
|------|-------|----------|
| `/analytics/overview` | `from, to` | `{from, to, orders, sales, deliveredRevenue, averageOrderValue, deliveryRate, rtoRate, courierSuccessRate, codOutstanding, lowStock, outOfStock, computedAt}` |
| `/analytics/sales` | `from, to, granularity=day\|week\|month` | `{granularity, buckets[{start, orders, cancelled, sales, deliveredOrders, deliveredRevenue, partial}], totals{orders, cancelled, sales, deliveredOrders, deliveredRevenue, averageOrderValue, returnedOrders, deliveryRate, codCollected}}`. Sales = orders created in the range, not cancelled; delivered = orders delivered in the range (by delivery date). Empty buckets are zeros; `partial` = the bucket contains today. |
| `/analytics/top-products` | `from, to, level=product\|variant, by=revenue\|quantity, limit (1–50, default 10)` | `{rows[{productId, productName, variantId?, variantName?, sku?, quantity, revenue, orders}]}`: orders not cancelled; revenue = item line totals before the order discount; current product names |
| `/analytics/funnel` | `from, to` | `{created, steps[{status: CREATED\|CONFIRMED\|PACKED\|SHIPPED\|DELIVERED, count, rate}], returned, cancelledBeforeShipping, stillOpen}`: orders created in the range and every status they ever reached |
| `/analytics/sources` | `from, to` | `{rows[{source, orders, sales, delivered, deliveryRate}]}`, all five sources |
| `/analytics/returns` | `from, to` | `{rto{count, base, rate}, afterDelivery{count, base, rate}, byReason[{kind, reason, returns, units, damaged, loss}], totalLoss}`. RTO = returned / (delivered + returned) orders finished in the range; after delivery = after-delivery returns created / orders delivered |
| `/analytics/couriers` | `from, to` | `{rows[{provider, delivered, returned, successRate, codMismatches, collected, averageDeliveryHours}]}`: shipments finished in the range |
| `/analytics/cod-outstanding` | — | `{couriers[...same as /cod/summary], total}` (now, not cached) |
| `/analytics/stock` | — | `{low, out}` (now, not cached) |

Errors: `400 VALIDATION_FAILED`, `403 FORBIDDEN` (no `ANALYTICS_VIEW`; `PLATFORM_ADMIN`), `401`, `503
ANALYTICS_TIMEOUT` (a pipeline took more than 5 s: try a shorter range).

---

## 9c. Expenses and profit

Full design: `modules/PROFIT.md`. Permissions **`PROFIT_VIEW`** (profit, margins, expense lists) and
**`EXPENSE_MANAGE`** (expense writes), both owner and accountant by default. Money in integer poisha
(profit is signed: a loss is negative); margins in basis points (10000 = 100 %), `null` without
revenue. Another shop's expense id → `404 NOT_FOUND` (never `403`); a `shopId` in a body or query is
ignored. `PLATFORM_ADMIN` → `403`.

**Expenses**

| Method | Path | Auth | Request → Response |
|--------|------|------|--------------------|
| POST | `/expenses` | `EXPENSE_MANAGE` | `{requestId (UUID), category (ADS\|PACKAGING\|SALARY\|RENT\|UTILITIES\|OTHER), amount (1–1000000000), expenseDate (YYYY-MM-DD, Dhaka day, not in the future, not before 2020-01-01), note? (≤ 500, required for OTHER)}` → `201 ExpenseResponse`. Same `requestId` + same body → `200` with the first expense; different body → `409 REQUEST_ID_REUSED` |
| GET | `/expenses` | `PROFIT_VIEW` or `EXPENSE_MANAGE` | `?from&to (Dhaka days, inclusive, on expenseDate)&category&archived=false (default)\|true\|all&page=0&size=20 (≤100)` → `{content: [ExpenseResponse], page, size, totalElements, totalPages, totalAmount}`, `expenseDate` desc then id desc; `totalAmount` = sum of the whole filter |
| GET | `/expenses/{id}` | `PROFIT_VIEW` or `EXPENSE_MANAGE` | → `ExpenseResponse` |
| PATCH | `/expenses/{id}` | `EXPENSE_MANAGE` | `{category?, amount?, expenseDate?, note? ("" clears), version}` → `ExpenseResponse`. Archived → `409 EXPENSE_ARCHIVED`; stale version → `409 CONCURRENT_MODIFICATION` |
| POST | `/expenses/{id}/archive` | `EXPENSE_MANAGE` | → `ExpenseResponse` (`archived: true`); out of every total. Already archived → `200`, no change |

`ExpenseResponse {id, category, amount, expenseDate, note, archived, archivedAt, archivedByName,
createdByName, createdAt, updatedByName, updatedAt, version}`. Unknown `category` or a decimal
`amount` → `400 MALFORMED_REQUEST`.

**Profit** (all `GET`, `PROFIT_VIEW`; range rules as in §9b: `from`/`to` both or neither, default the
last 30 days, `to` not in the future, at most 366 days; cached per shop for 2 minutes, an expense write
refreshes that shop at once)

| Path | Query | Response |
|------|-------|----------|
| `/profit/summary` | `from, to` | `{from, to, computedAt, partial, revenue, costOfGoods, grossProfit, grossMarginBasisPoints, courierCharges, codFees, returnFees, damagedCost, missingCost, expenses, netProfit, includedOrders, excludedOrders{count, revenue, costUnknown{count, revenue}, feesUnknown{count, revenue}}, includedReturns, excludedReturns{count, lossNotEntered, costUnknown}, pendingReturns, afterDeliveryReturns{count, units}}`. Revenue, cost of goods and courier fees: orders delivered in the range whose item costs and courier fees are known; return losses by receive date; expenses by expense date |
| `/profit/products` | `from, to, level=product\|variant, sort=grossProfit\|revenue\|margin, limit (1–50, default 20)` | `{level, sort, rows[{productId, variantId?, name, variantName?, sku?, quantity, revenue, cost, grossProfit, marginBasisPoints}], uncosted[{productId, variantId?, name, variantName?, sku?, excludedUnits, excludedRevenue}]}`: costed orders delivered in the range; revenue = line totals before the order discount |
| `/profit/expenses-by-category` | `from, to` | `{categories[{category, total, count}] (all six), total, count}`; archived expenses not counted |
| `/profit/excluded-orders` | `from, to, reason=COST_UNKNOWN\|FEES_UNKNOWN, page, size (≤100)` | page of `{orderId, orderNumber, deliveredAt, total, reasons[]}`, newest delivery first |

Errors: `400 VALIDATION_FAILED`, `403 FORBIDDEN`, `401`, `503 PROFIT_TIMEOUT` (a pipeline took more than
5 s: try a shorter range).

Order and return items carry `unitCost` (the variant's cost price when the item was added) only for
users with `REPORT_VIEW`, and only when it is known.

---

## 9d. Audit log (Phase 3)

Full design: `modules/AUDIT.md`. Owner-only (`SHOP_OWNER` role). Append-only: no POST, PUT, PATCH or DELETE.

| Method | Path | Auth | Query → Response |
|--------|------|------|------------------|
| GET | `/audit-logs` | `SHOP_OWNER` | `?from&to (YYYY-MM-DD Dhaka, default last 30 days, max 366 days)&action&actorId&targetType&targetId&page&size (≤100, default 50)` → page of `{id, action, targetType, targetId, actorId, actorName, actorRole, summary, details, createdAt}` (`ip` is never returned to shop owners) |
| GET | `/audit-logs/actions` | `SHOP_OWNER` | `[{action, label}]` (shop actions for the filter dropdown) |

Errors: `400 VALIDATION_FAILED`, `403 FORBIDDEN` (staff or `PLATFORM_ADMIN`), `401`.

---

## 9e. Subscription plans (Phase 3)

Full design: `modules/SUBSCRIPTION.md`. Plans (`FREE`, `STARTER`, `PRO`) and limits (`ORDERS_PER_MONTH`, `ACTIVE_PRODUCTS`, `STAFF_USERS`) come from configuration. Exceeding a limit on order create, product create/unarchive, or staff invite/re-enable returns **`402 PLAN_LIMIT_REACHED`** with `details: {limitType, limit, used, plan}`. `PLATFORM_ADMIN` → `403`.

| Method | Path | Auth | Request / Response |
|--------|------|------|--------------------|
| GET | `/subscription` | any shop user | → `{plan, status, currentPeriodStart, currentPeriodEnd, limits, usage, pendingRequest?}` |
| GET | `/subscription/plans` | any shop user | → `[{plan, price, limits}]` |
| POST | `/subscription/upgrade-requests` | `SHOP_OWNER` | `{requestId (UUID), toPlan}` → `201 PlanRequestResponse` (`200` on same `requestId` replay). Audited `PLAN_UPGRADE_REQUESTED` |
| GET | `/subscription/upgrade-requests` | `SHOP_OWNER` | `?page=0&size=20 (≤100)` → page of `PlanRequestResponse`, newest first |
| POST | `/subscription/upgrade-requests/{id}/cancel` | `SHOP_OWNER` | Pending request only → `200 PlanRequestResponse` (`CANCELLED` + mock refund) |

Errors: `400 VALIDATION_FAILED` (`toPlan` not higher), `402 PAYMENT_FAILED` / `PLAN_LIMIT_REACHED`, `403 FORBIDDEN`, `404 PLAN_REQUEST_NOT_FOUND`, `409 PLAN_REQUEST_PENDING` / `PLAN_REQUEST_NOT_PENDING`.

---

## 9f. Platform admin (Phase 3)

Full design: `modules/PLATFORM.md`. Every endpoint requires role `PLATFORM_ADMIN` (`403 FORBIDDEN` for all shop users; `401` unauthenticated). `PLATFORM_ADMIN` has `shopId = null` and gets `403` on all shop endpoints. All writes are audited with `scope = PLATFORM`.

| Method | Path | Query / Body → Response |
|--------|------|-------------------------|
| GET | `/platform/shops` | `?status (ACTIVE\|SUSPENDED)&plan (FREE\|STARTER\|PRO)&q (name/phone/ownerEmail)&page=0&size=20 (≤100)` → page of `PlatformShopRow` |
| GET | `/platform/shops/{shopId}` | → `PlatformShopDetailResponse` (shop profile, owner summary, subscription, usage, counts, suspension state; `404` if unknown) |
| POST | `/platform/shops/{shopId}/suspend` | `{reason (≤300)}` → `PlatformShopDetailResponse`. Sets `SUSPENDED`, revokes shop user tokens, audits `PLATFORM_SHOP_SUSPENDED`. Already suspended → `200` no-op |
| POST | `/platform/shops/{shopId}/activate` | `{}` → `PlatformShopDetailResponse`. Sets `ACTIVE`, audits `PLATFORM_SHOP_ACTIVATED` |
| PUT | `/platform/shops/{shopId}/plan` | `{plan, periodDays?, note (≤300)}` → `SubscriptionResponse`. Up or down; audited `PLATFORM_PLAN_CHANGED` |
| GET | `/platform/plan-requests` | `?status (default PENDING_APPROVAL)&page=0&size=20 (≤100)` → page of `PlatformPlanRequestRow`, oldest first |
| POST | `/platform/plan-requests/{id}/approve` | `{note?}` → `PlatformPlanRequestRow`. Only `PENDING_APPROVAL` (else `409 PLAN_REQUEST_NOT_PENDING`); activates/extends plan; audited `PLATFORM_UPGRADE_APPROVED` |
| POST | `/platform/plan-requests/{id}/reject` | `{note (≤300)}` → `PlatformPlanRequestRow`. Refunds mock payment; audited `PLATFORM_UPGRADE_REJECTED` |
| GET | `/platform/stats` | → `{shops: {total, active, suspended}, plans, ordersThisMonth, ordersToday, newShopsLast30Days, pendingPlanRequests, computedAt}` (5 min cache, `503 PLATFORM_STATS_TIMEOUT` if >5s) |
| GET | `/platform/audit-logs` | `?shopId&scope (SHOP\|PLATFORM)&action&from&to (Dhaka days)&page=0&size=50 (≤100)` → page of `PlatformAuditLogResponse` (includes client `ip`) |

---

## 9g. Realtime live updates (Phase 3)

Full design: `modules/REALTIME.md`. Any logged-in shop user. `PLATFORM_ADMIN` → `403`. With
`REALTIME_ENABLED=false` the ticket endpoint answers `404` and `/ws/events` does not exist; the app
then polls.

| Method | Path | Auth | Request → Response |
|--------|------|------|--------------------|
| POST | `/realtime/ticket` | any shop user | → `{ticket, expiresInSeconds: 30}` (`Cache-Control: no-store`). Single use; bound to the caller's user, shop (from the JWT), permissions and `tokenVersion`. |

**Socket protocol** (`GET /ws/events`, WebSocket upgrade, same origin; not under `/api/v1`):

1. The upgrade needs an allowed `Origin` header (`REALTIME_ALLOWED_ORIGINS`, default `APP_URL`);
   otherwise `403`, no upgrade. Nothing goes in the URL: no token, no ticket.
2. First client message within 5 s: `{"type":"auth","ticket":"..."}`. Server → `{"type":"ready"}`.
3. Server → client events (≤ 200 bytes, ids only, never personal data or money):
   `{"type":"ORDER_CHANGED","id":"6745b2...","at":"2026-12-03T10:15:00Z"}`. Types and the permission a
   session needs to receive them: `ORDER_CHANGED` / `SHIPMENT_CHANGED` (`ORDER_VIEW`),
   `RETURN_CHANGED` (`RETURN_VIEW`), `STOCK_CHANGED` (`STOCK_VIEW`), `NOTIFICATION_CREATED` (the
   notification's own required permission). `id: null` = "several changed".
4. Client may send `{"type":"ping"}` → `{"type":"pong"}`. Anything else is ignored. Messages over 1 KB close the socket (`1009`).
5. Close codes: `4000 RENEW` (15 min max age: get a new ticket, reconnect at once), `4401` (ticket
   missing / expired / reused, user disabled, token revoked), `4403` (shop suspended / no shop),
   `4409` (too many sockets: 5 per user, 200 per shop; the oldest is closed).

---

## 9. Dashboard

| Method | Path | Auth | Request → Response |
|--------|------|------|--------------------|
| GET | `/dashboard/summary` | `ORDER_VIEW` | → `{ordersByStatus: {PENDING: 12, ...}, todayOrders, lowStockCount}`. Money fields (`todayRevenue`, `codPendingAmount`) only with `REPORT_VIEW`. |

Simple counts only. Real analytics is Phase 2+.

---

## 10. Operational (not under `/api/v1`)

| Method | Path | Auth | Notes |
|--------|------|------|-------|
| GET | `/actuator/health` | public | liveness for hosting |
| GET (upgrade) | `/ws/events` | ticket in first message | live-update WebSocket, see §9g |
| GET | `/swagger-ui.html`, `/v3/api-docs` | public in `dev` only | disabled in `prod` |
