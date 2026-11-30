# Invoice PDF module — Design (Phase 2)

Status: **backend built** (2026-11-30), frontend not yet. Package `com.sellerdesk.invoice`;
OpenPDF 3.0.5; fonts in `backend/src/main/resources/fonts/`. Differences from the first draft are
noted where they occur (§7 cache, §9 class names).

Printable documents for orders: a **customer invoice** (with prices) and a **packing slip**
(no prices) for one order, and **one combined PDF** for many selected orders (a packing batch).
Read-only: nothing is stored, every PDF is generated on request from the order and shop data.

`docs/SCOPE.md` lists "Invoice PDF" under Phase 2; this document moves it into scope.

---

## 1. Decisions (and why)

| Decision | Why |
|----------|-----|
| **Generated on request, never stored.** No `invoices` collection, no files in Cloudinary. | The order already holds everything as snapshots (`ORDER.md` §1). Storing PDFs would mean a second copy that can drift, storage cost, and personal data (phone, address) in files that need their own deletion rules. Generating one page takes milliseconds. |
| **Everything printed comes from the order snapshot**, except the shop header (name, logo, phone, address). | The invoice must show what was agreed with the customer, even if the product was renamed or repriced later. The shop header is the shop's *current* identity, which is what a customer expects on a reprint. |
| **Library: OpenPDF** with its glyph layout (`LayoutProcessor`, which shapes text through the JDK's built-in HarfBuzz). See §3. | It is the only free option here that can render Bangla conjuncts and vowel signs correctly. openhtmltopdf is nicer to write templates for, but its PDF engine (PDFBox) does not shape Bangla. |
| **Font: Noto Sans Bengali + Noto Sans** (Regular and Bold), bundled in the jar, embedded as a subset in every PDF. | Works on every printer and PDF viewer without installed fonts; SIL Open Font License allows bundling and embedding (§4). |
| **Permission: `ORDER_VIEW`** for both documents. | Everyone who may open the order already sees its prices and address on the order page; a separate permission would protect nothing. |
| **Bulk = one PDF, at most 50 orders**, each order starting on a new page. | Same limit as `POST /orders/bulk-status`, so "select a page of orders → confirm → pack → print slips" uses one selection. 50 pages fit easily in memory on a 512 MB instance. |
| **The PDF is built completely in memory, then sent.** | If generation fails halfway, the client still gets a proper JSON error instead of a broken half-downloaded file. Size is bounded (≤ 50 orders). |
| **The logo is optional decoration.** Any problem fetching or reading it → the PDF is generated without it. | A slow or broken image host must never stop a packer from printing 50 slips (§7). |
| **Not a VAT invoice.** | A Bangladeshi VAT invoice (Mushak 6.3) needs a BIN, VAT amounts and its own numbering; out of scope. The document says "Invoice" and uses the order number. |

---

## 2. Documents

### 2.1 Customer invoice (one order)

For the customer, put in the parcel or sent as a file over Messenger / WhatsApp.

```
┌──────────────────────────────────────────────────────────────┐
│ [logo]  Shop name                              INVOICE       │
│         01712-345678 · shop address            SD-1042       │
│         facebook.com/shop                      30 Nov 2026   │
├──────────────────────────────────────────────────────────────┤
│ Bill to / deliver to                 Payment                 │
│ রহিম উদ্দিন                            Cash on delivery         │
│ 01812-345678                                                 │
│ বাড়ি ১২, রোড ৫, মিরপুর, ঢাকা                                   │
├──────────────────────────────────────────────────────────────┤
│ #  Item                     SKU      Qty   Unit price  Amount│
│ 1  কটন পাঞ্জাবি — L          PNJ-L     2     ৳1,250    ৳2,500 │
│ 2  Cap — One size           CAP-1     1       ৳300      ৳300 │
├──────────────────────────────────────────────────────────────┤
│                                   Subtotal         ৳2,800    │
│                                   Discount          −৳100    │
│                                   Delivery charge     ৳60    │
│                                   Total            ৳2,760    │
│                                   Advance paid      −৳500    │
│                                   To pay on delivery ৳2,260  │
├──────────────────────────────────────────────────────────────┤
│ Thank you for your order.             Printed 30 Nov 2026 14:05│
└──────────────────────────────────────────────────────────────┘
```

- **Discount** and **Advance paid** rows are left out when they are 0.
- **Payment** line: "Cash on delivery" when `codAmount > 0`, "Paid in advance" when
  `codAmount = 0`.
- A **cancelled** or **returned** order: allowed, with a clear "CANCELLED" / "RETURNED" mark
  next to the title.
- Items: up to 50 rows. A long table continues on the next page with the header row repeated;
  the totals block is never split across two pages.

### 2.2 Packing slip (one order)

For the packer and the parcel. **No prices, no totals, no discount, no advance.**

```
┌──────────────────────────────────────────────────────────────┐
│ [logo]  Shop name                          PACKING SLIP      │
│         01712-345678                       SD-1042           │
│                                            30 Nov 2026       │
├──────────────────────────────────────────────────────────────┤
│ Deliver to                                                   │
│ রহিম উদ্দিন · 01812-345678                                     │
│ বাড়ি ১২, রোড ৫, মিরপুর, ঢাকা (landmark: মসজিদের পাশে)            │
│ Courier: Mock · Tracking: MCK-123   (only when shipped)      │
├──────────────────────────────────────────────────────────────┤
│ ☐  Item                         SKU        Qty               │
│ ☐  কটন পাঞ্জাবি — L              PNJ-L       2                │
│ ☐  Cap — One size               CAP-1       1                │
│                                 Total units 3                │
└──────────────────────────────────────────────────────────────┘
```

- A tick box per line, for checking while packing.
- **No COD amount** (it is money; the courier has it from the booking) and **no internal note**
  (it is internal, and the slip goes into the parcel).

### 2.3 Bulk PDF (many orders)

- One PDF with every selected order, in the **order the ids were sent** (the list's order on
  screen), each order starting on a **new page**. A long order may take more than one page.
- `type` chooses invoices or packing slips; one type per PDF.
- Page footer: "SD-1042 · page 1 of 2" counted **per order**, so a slip that spans two pages is
  obvious when the batch is sorted on the packing table.

---

## 3. Library choice

Both are free, Java, and work without a browser or native binaries.

| | **OpenPDF** (recommended) | **openhtmltopdf** |
|---|---|---|
| How a document is written | Java code: `Document`, `PdfPTable`, `Paragraph`, cells. | HTML + CSS template (e.g. Thymeleaf), converted to PDF. |
| **Bangla shaping** | **Yes**, through `LayoutProcessor`: text is laid out with `java.awt.font`, which uses HarfBuzz inside the JDK, so conjuncts (ক্ষ, শ্র), pre-base vowel signs (ি, ে) and reph (র্ক) come out right. Must be switched on explicitly. | **No.** It writes PDFs with PDFBox, which places one glyph per character without OpenType shaping. Latin and Arabic work; Bangla shows broken conjuncts and vowel signs in the wrong place. This alone rules it out. |
| Templates / styling | Verbose; layout changes need Java changes. | Very comfortable; designers can edit HTML/CSS. |
| Size of the dependency | One jar, ~2 MB. | openhtmltopdf + PDFBox + fontbox, ~10 MB, plus a template engine. |
| Licence | LGPL 2.1 **or** MPL 2.0 (our choice). Using it as an unmodified library in a closed SaaS is fine under either. | LGPL 2.1; PDFBox Apache 2.0. Also fine. |
| Maintenance | Active (LibrePDF), fork of iText 4 before its AGPL change. | The original project is archived; a community fork continues. |
| Headless server | `LayoutProcessor` needs `java.desktop` (AWT fonts) in headless mode. Works in a JRE; on Alpine it needs `freetype` and `fontconfig` packages (§4.3). | Pure Java. |

Not considered further: **iText 7/9 + pdfCalligraph** (shapes Bangla well, but AGPL or a paid
licence); **headless Chromium / Puppeteer** (perfect rendering, but ~300 MB and too much memory
for a 512 MB instance); **JasperReports** (heavy, report-oriented, same shaping problem).

**Recommendation: OpenPDF with `LayoutProcessor`.** Correct Bangla is the requirement; template
comfort is not. The layout code lives in one class per document (§9), built from small helpers
(`header`, `addressBlock`, `itemsTable`, `totals`), so it stays readable.

**Spike before building (step 0).** Render a test page with the strings in §10.3 in the real
runtime (Docker image, Alpine JRE), open it in Chrome, Adobe Reader and a phone viewer, and check
the conjuncts by eye. If shaping is wrong there, stop and come back to this decision: no other
free Java option shapes Bangla.

---

## 4. Font: Noto Sans Bengali

### 4.1 Which files

| File | Covers |
|------|--------|
| `NotoSansBengali-Regular.ttf`, `NotoSansBengali-Bold.ttf` | Bengali script, including ৳ (U+09F3) and Bangla digits |
| `NotoSans-Regular.ttf`, `NotoSans-Bold.ttf` | Latin letters, digits, punctuation, `—`, `−`, `☐` fallback if missing |

Static (not variable) TTF files from the official Noto release (github.com/notofonts/bengali and
notofonts/latin-greek-cyrillic). Both families are designed to match, so mixed text such as
"কটন Panjabi — L" looks even.

Text is split into runs per script: Bengali characters use Noto Sans Bengali, the rest Noto Sans
(OpenPDF `FontSelector`, which picks the first font that has the glyph).

### 4.2 Licensing

- Noto fonts are under the **SIL Open Font License 1.1** (OFL).
- The OFL **allows** bundling the fonts with software (also commercial, also closed source) and
  **embedding** them in documents such as our PDFs.
- Conditions we follow: ship the licence text with the fonts (`OFL.txt` next to them in the jar
  and in the repository); do not sell the fonts on their own; do not modify them (we do not; a
  modified font would also have to be renamed).
- Embedded subsets in a PDF are explicitly fine under the OFL (that is "use", not
  "redistribution of the font").

### 4.3 How it is bundled

```
backend/src/main/resources/fonts/
├── NotoSansBengali-Regular.ttf
├── NotoSansBengali-Bold.ttf
├── NotoSans-Regular.ttf
├── NotoSans-Bold.ttf
├── OFL.txt
└── README.md      source URL, release version and SHA-256 of each file
```

- Loaded **once at startup** from the classpath (`InvoiceFonts` bean): a missing or broken font
  file fails startup with a clear message, not the first print.
- Embedded with `BaseFont.IDENTITY_H, BaseFont.EMBEDDED`: only the glyphs actually used are put
  into each PDF (a subset), so a one-page invoice stays small (target < 100 KB without logo).
- Adds ~1.5 MB to the jar. The files are binary; `.gitattributes` marks `*.ttf binary` so Git
  never converts line endings in them.
- **Docker:** the runtime stage (`eclipse-temurin:21-jre-alpine`) gets
  `RUN apk add --no-cache freetype fontconfig` (~2 MB). AWT's font code needs them on Alpine even
  though we never use system fonts. `-Djava.awt.headless=true` is set (Spring Boot sets it by
  default; stated anyway).
- **Startup self-check:** at `ApplicationReadyEvent`, render one line of Bangla into a throwaway
  PDF. Failure → `ERROR` log ("PDF fonts not usable: …"). The CI `docker-image` smoke test checks
  the log for it, so a broken image never reaches Render unnoticed.

---

## 5. Content and formatting

### 5.1 Sources

| Printed | Source |
|---------|--------|
| Shop name, phone, email, address, Facebook page | `ShopService` (current shop of the user) |
| Logo | Shop logo in Cloudinary, if any (§7) |
| Order number | `orderNumberPrefix` + `-` + `orderNumber` (`SD-1042`), as everywhere else |
| Order date | `createdAt`, Asia/Dhaka |
| Customer name, phone, address | `order.customer` snapshot (name, phone, delivery `Address`: line, area, district, note) |
| Items | `order.items` snapshots: `productName`, `variantName`, `sku`, `quantity`, `unitPrice`, `lineTotal` |
| Money | `subtotal`, `discount`, `deliveryCharge`, `total`, `advancePaid`, `codAmount` from the order. **Nothing is recomputed.** |
| Courier, tracking | `order.shipping` (packing slip, when set) |
| Printed at | now, Asia/Dhaka |

### 5.2 Money

- Stored as integer poisha; printed as taka by one helper, `Taka.format(long poisha)`, the same
  rules as the frontend `formatTaka`: `৳` sign, Indian grouping (`৳1,00,000`), decimals only when
  not whole (`৳450.50`), minus sign `−` for deductions shown as negative (`−৳100`).
- Integer arithmetic only (`/ 100`, `% 100`); no `double`, no `NumberFormat` currency (its output
  differs between JDK versions and locales).
- Digits: Latin (`0–9`), like the app.

### 5.3 Dates

- `Asia/Dhaka`, always (the server runs in UTC). Format `30 Nov 2026`; "Printed" adds `14:05`.
- An order created at 2026-11-29 19:30 UTC is printed as **30 Nov 2026**.

### 5.4 Text

- Labels are English, like the app (no Bangla or bilingual labels). Bangla comes from the data: customer
  names, addresses, product names.
- All user text is drawn as plain text (no markup interpretation), so a product called
  `<b>Test</b>` prints exactly like that.
- Very long values wrap inside their cell; nothing is cut off.
- Page: **A4 portrait**, 15 mm margins, for both documents.

---

## 6. Endpoints

Base `/api/v1`. The shop is always the logged-in user's (JWT); no `shopId` anywhere.

| Method | Path | Permission | Request → Response |
|--------|------|------------|--------------------|
| GET | `/orders/{id}/invoice` | `ORDER_VIEW` | `?download=true` optional → `200 application/pdf` |
| GET | `/orders/{id}/packing-slip` | `ORDER_VIEW` | `?download=true` optional → `200 application/pdf` |
| POST | `/orders/documents` | `ORDER_VIEW` | `{type: INVOICE \| PACKING_SLIP, orderIds: [1–50 ids, unique]}` → `200 application/pdf` |

**Why POST for bulk:** the list of ids is a request body, not a resource address, and 50 ids
would make a long URL. It changes nothing on the server (documented as safe to repeat).

### 6.1 Response headers

| Header | Value |
|--------|-------|
| `Content-Type` | `application/pdf` |
| `Content-Disposition` | `inline; filename="invoice-SD-1042.pdf"` (the browser shows it), or `attachment; …` with `?download=true`. Bulk: `attachment; filename="packing-slips-2026-11-30-1405.pdf"`. Names are ASCII only (prefix is A–Z/0–9 by validation), so no `filename*` encoding is needed. |
| `Content-Length` | exact size (the PDF is built in memory first) |
| `Cache-Control` | `no-store`: the file holds a customer's phone and address; no browser or proxy may keep it |
| `X-Content-Type-Options` | `nosniff` (already global) |

### 6.2 Errors

Errors are the usual JSON `ApiError` with `Content-Type: application/json`, also on these
endpoints.

- The frontend sends `Accept: application/pdf, application/json`, so Spring may answer with
  either; a request that accepts only `application/pdf` still gets the JSON error (the global
  handler writes it regardless of `Accept`; covered by a test).
- The frontend requests `responseType: 'blob'`; on an error it reads the blob as JSON and then
  uses `getApiError` as usual.

| Situation | Status | `code` |
|-----------|--------|--------|
| Order id unknown, malformed **or of another shop** | 404 | `NOT_FOUND` |
| Bulk: any id unknown / of another shop | 404 | `NOT_FOUND`, `fieldErrors[orderIds[i]]` per missing id; **no PDF** |
| Bulk: 0 or more than 50 ids, duplicates, unknown `type` | 400 | `VALIDATION_FAILED` / `MALFORMED_REQUEST` |
| No `ORDER_VIEW`; `PLATFORM_ADMIN` | 403 | `FORBIDDEN` |
| No / bad token | 401 | |
| Too many PDFs being generated at once on this instance | 503 | `PDF_BUSY` ("Try again in a moment") |
| Generation failed (bug, font problem) | 500 | `INTERNAL_ERROR` (logged with traceId) |

**Load guard.** At most **4** PDF generations run at the same time per instance (a `Semaphore`,
wait up to 5 s, then `503 PDF_BUSY`). Bulk PDFs are CPU-heavy compared with JSON; this keeps a
burst of bulk prints from starving normal requests on a small Render instance.

---

## 7. Logo

The logo is decoration. **No logo problem ever fails a PDF.**

- **What is fetched:** not the stored original (could be a 2000 px WebP, which OpenPDF cannot
  embed), but a Cloudinary *derived* URL built on the server from the stored logo URL: the
  transformation `c_limit,w_400,h_160` is inserted after `/image/upload/` and the extension is
  changed to `.png`. Small, and always a format OpenPDF reads; the response must start with the
  PNG signature.
- **Only from Cloudinary:** the URL must be `https://res.cloudinary.com/<our cloud name>/…`;
  anything else is not fetched (defence against SSRF if a logo URL were ever tampered with).
- **Limits:** connect timeout 2 s, whole request 3 s, at most 512 KB read; redirects not followed.
- **Cached** in a Caffeine cache inside `CloudinaryLogoFetcher` (not a Spring cache in
  `CacheConfig`, because hits and failures need different lifetimes): key = the derived URL (a new
  upload gets a new URL, so no stale logo), value = PNG bytes, 1 hour, max 200 entries (~ 10 MB
  worst case). A **failure is cached for 5 minutes** too ("no logo"), so a bulk print of 50
  slips tries at most once and does not wait 50 × 3 s.
- **Any failure → no logo:** timeout, DNS error, non-200 status, too large, not an image, or
  OpenPDF cannot read it. The header then shows only the shop name. One `WARN` log per
  failure: HTTP status or exception class. No URL, no secrets.
- Implementation: a small `LogoFetcher` interface with an HTTP implementation, so tests can
  make it slow, fail or return garbage.

---

## 8. Rules

1. The shop always comes from `TenantContext`; orders are read only through `OrderService`
   (tenant-scoped). Another shop's order is `404`, exactly like an unknown id.
2. Nothing is written: no collection, no file, no timeline entry for a print.
3. Money and text come from the order snapshot; nothing is recomputed or re-read from products
   or customers.
4. All dates in Asia/Dhaka.
5. The packing slip never contains a price, total, discount or advance (tested).
6. A logo problem never fails a PDF.
7. No personal data in logs (no names, phones, addresses).

---

## 9. Backend structure

New module `com.sellerdesk.invoice` (depends on `order` and `shop`, nothing depends on it):

```
com.sellerdesk.invoice
├── controller   InvoiceController        (3 endpoints, headers, ?download)
├── service      InvoiceService           (load orders + shop, missing ids → 404, logo, guard)
│                OrderPdfRenderer         (document lifecycle, new page per order, per-order footer)
│                InvoiceLayout            (invoice layout)
│                PackingSlipLayout        (packing slip layout, drawn tick boxes)
│                PdfBlocks                (shared helpers: header, address, cells, Dhaka dates)
│                InvoiceFonts             (loads the TTFs once per JVM; splits text into Bengali / Latin runs)
│                PdfFontsSelfCheck        (renders Bangla at startup, logs "PDF fonts ready")
│                PdfGenerationGuard       (at most 4 at once, else 503 PDF_BUSY)
│                Taka                     (poisha → "৳1,250.50")
│                LogoFetcher, CloudinaryLogoFetcher
│                DocumentOrdersNotFoundException (404 with fieldErrors per missing id)
├── dto          BulkDocumentRequest {type, orderIds}
└── model        DocumentType {INVOICE, PACKING_SLIP}
```

No `repository` package: the module stores nothing.

**Font runs.** OpenPDF's `FontSelector` picks the first font that has a glyph, so a space or a
joiner could switch fonts in the middle of a Bangla word and break shaping. `InvoiceFonts` splits
by script instead: Bengali block, ZWJ/ZWNJ, dandas → Noto Sans Bengali; everything else → Noto
Sans; spaces stay in the current run.

**ActualText.** `LayoutProcessor.setWriteActualText()` stores the original characters next to
the shaped glyphs, so copy and paste and text extraction return the real Bangla text, including
conjuncts. The tests rely on this (§10.3).

Changes elsewhere:
- `OrderService.forDocuments(ids)`: one tenant-scoped `$in` query
  (`OrderRepository.findByShopIdAndIdIn`), returns `OrderForDocument` records by id; malformed
  ids are simply missing.
- `ShopService.documentHeader()`: name, phone, email, address, Facebook page, logo URL.
- `GlobalExceptionHandler`: every error sets `Content-Type: application/json` explicitly (§6.2).
- `pom.xml`: `openpdf` 3.0.5 without `brotli4j` (native libraries, only for reading
  Brotli-compressed PDFs); test scope `pdfbox` 3.0.5 for reading PDFs in tests.
- `.gitattributes`: `*.ttf`, `*.otf`, `*.pdf` are binary.
- `Dockerfile`: `apk add --no-cache freetype fontconfig ttf-dejavu` in the runtime stage; CI's
  Docker smoke test checks the startup log for "PDF fonts ready".
- `ARCHITECTURE.md` module list, `API.md` §7a.
- Frontend (separate task): "Invoice" / "Packing slip" buttons on the order page, "Print slips" /
  "Print invoices" in the order list bulk bar.

---

## 10. Tests

PDFs are read back with **PDFBox** (test scope only): it parses the file and extracts text.

### 10.1 Unit tests

- `Taka`: 0 → `৳0`; 45000 → `৳450`; 45050 → `৳450.50`; 10000000 → `৳1,00,000`;
  12345678 → `৳1,23,456.78`; negative → `−৳60.50`.
- Date: `2026-11-29T19:30:00Z` → `30 Nov 2026`.
- Writers (no Spring, no DB), built from a hand-made order:
  - Output starts with `%PDF-`, PDFBox opens it, ≥ 1 page, size > 1 KB.
  - Invoice text contains `SD-1042`, `৳2,800`, `৳60`, `৳2,760`, `৳500`, `৳2,260`, shop name.
  - Discount row absent when discount is 0.
  - Packing slip text contains `SD-1042`, the SKUs and quantities, and **no** `৳` at all.
  - 50 items → more than one page; header row repeated; totals on the last page.
- `LogoFetcher` fakes: throws, times out (fake clock), returns HTML instead of PNG, returns
  600 KB → PDF still generated, no logo; second call within 5 min does not fetch again.
- Non-Cloudinary URL → not fetched.

### 10.2 Integration tests (`MongoIntegrationTestBase`, MockMvc)

- `GET /orders/{id}/invoice` → `200`, `Content-Type: application/pdf`, `Content-Disposition`
  `inline; filename="invoice-SD-1.pdf"`, `?download=true` → `attachment`, `Cache-Control:
  no-store`, body is a valid PDF with the order number and totals.
- Packing slip endpoint: same headers, no prices in the text.
- Snapshot: rename the product and change the customer after the order → PDF shows the old names.
- Bulk: 3 orders → one PDF, ≥ 3 pages, the three order numbers in the requested order; each
  order starts on a new page (page text of page 1 has only the first number).
- Bulk limits: 0 ids → 400; 51 ids → 400; duplicate ids → 400; unknown `type` → 400.
- Bulk with one unknown id → 404 with that id in `fieldErrors`, no PDF.
- Permissions: user without `ORDER_VIEW` → 403 on all three; `PLATFORM_ADMIN` → 403; no token
  → 401; packer (has `ORDER_VIEW`) → 200.
- `Accept: application/pdf` only + unknown id → 404 with a JSON body.
- Load guard: semaphore exhausted (test hook) → `503 PDF_BUSY`.

### 10.3 Bangla

- Customer name `রহিম উদ্দিন`, address `মিরপুর, ঢাকা`, product `কটন পাঞ্জাবি`.
- The PDF's font list contains an embedded subset of `NotoSansBengali` (PDFBox:
  `PDFont.getName()` ends with `+NotoSansBengali-Regular`).
- Text extraction contains `ঢাকা` (no conjunct and no pre-base vowel, so it extracts reliably).
  **Limitation:** after shaping, a conjunct or a reordered vowel sign is one glyph or a glyph in a
  different position; text extraction of those may not return the original characters exactly.
  So exact extraction is asserted only for simple words; correct shaping is checked by eye.
- **Manual visual check** (spike in §3 and before each release that touches the layout), in
  Chrome, Adobe Reader and a phone viewer: `ক্ষ`, `শ্রী`, `কি`, `কে`, `কৌ`, `র্ক`, `ন্ত্র`,
  `৳১২৩`, mixed `কটন Panjabi — L`.

### 10.4 Tenant isolation (`TenantIsolationTest`, `@Nested class Invoices`)

- Shop B's order id on `/orders/{id}/invoice` and `/orders/{id}/packing-slip` as shop A → `404`
  (never 403), `assertHiddenFromOtherShop(...)`.
- Bulk as shop A with `[A's order, B's order]` → `404`, B's id in `fieldErrors`, no PDF (so no
  A data either, and nothing of B).
- A's PDF never contains B's shop name or B's customer name (both seeded with distinct names).
- A `shopId` in the bulk body is ignored.

---

## 11. Resolved questions (2026-11-30)

| # | Question | Decision |
|---|----------|----------|
| 1 | Page size | **A4 portrait** for both documents. No A5 or thermal layout. |
| 2 | Labels language | **English** labels; Bangla only from the data (names, addresses, products). |
| 3 | Digits | **Latin** digits (`৳2,760`). |
| 4 | Cancelled / returned orders | **Allowed**, with a "CANCELLED" / "RETURNED" mark next to the title. |
| 5 | Packing slip content | **No prices at all** (no COD amount) and **no internal note**. |
| 6 | Permission | **`ORDER_VIEW`** for invoice, packing slip and bulk. No new permission. |
| 7 | Bulk with a missing id | **Fail the whole request**: `404`, missing ids in `fieldErrors`, no PDF. |
| 8 | Invoice number | **The order number** (`SD-1042`). Not a VAT (Mushak 6.3) invoice. |
| 9 | Footer | **Fixed** "Thank you for your order." No new shop setting. |
| 10 | Bulk limit | **50** ids, same as bulk status change. |
| 11 | Print record | **None**: printing writes nothing. |
