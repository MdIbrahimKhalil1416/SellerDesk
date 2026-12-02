# Phase 3 — Prompts for the coding agent

Ready-to-paste prompts, one BACKEND and one FRONTEND prompt per module, in the order of
`docs/PHASE3_PLAN.md` §1. They work with any coding agent. Paste one prompt per session; run
the backend prompt of a module before its frontend prompt, and finish a module before the
next. Each prompt repeats the full rule list on purpose, so it can be pasted alone.

## 1. Expense and Profit

### 1. Expense and Profit — BACKEND prompt

```text
You are implementing the BACKEND of the "Expense and Profit" module of SellerDesk (Phase 3).
Design doc: docs/modules/PROFIT.md

Task: The backend is already built (packages com.sellerdesk.expense and com.sellerdesk.profit). Verify it against PROFIT.md, especially section 11. Add the hand-check example of section 11.1 as a ProfitCalculator unit test (netProfit = 227400 poisha) if missing. Fix any gap between code and doc (with tests). Do not rewrite working code.

Rules (all mandatory):
1. First read CLAUDE.md, docs/PHASE3_PLAN.md and the module doc named above, completely.
   Implement exactly as designed. If something in the doc is impossible or unclear, choose the
   option closest to the doc and record it in the doc's "Assumptions" section. Do not add features.
2. Multi-tenancy: shopId only from the JWT (CurrentUser / TenantContext), never from body, path or
   query (only /api/v1/platform/** may take a shop id from the path). Every tenant query includes
   shopId; every new index starts with shopId (documented TTL/platform exceptions only).
   Another shop's id -> 404, never 403.
3. Money is integer poisha (long). No double/float for money or rates.
4. Controllers return DTOs only; validate input DTOs with @Valid; all errors go through the global
   exception handler with the standard error format.
5. Secrets only from environment variables; never hardcode, log or commit them.
6. Reuse the classes listed in the doc's "Files and classes to reuse"; do not duplicate helpers.
7. Tests: unit tests for service logic; integration tests extend
   com.sellerdesk.testsupport.MongoIntegrationTestBase; tenant-owned data gets a @Nested class in
   TenantIsolationTest (assertHiddenFromOtherShop: cross-shop id -> 404 on every {id} endpoint,
   lists show only own data, shopId in body ignored, referenced ids from another shop -> 404).
8. Update docs/API.md and docs/SCHEMA.md, plus the other docs the module doc lists.
9. Run, one at a time (never two test runs in parallel):
     cd backend && .\mvnw.cmd test        (the FULL suite, not a subset)
     cd frontend && npm run typecheck && npm run lint && npm run build
   Report each result (pass/fail, test counts, failures).
10. Never skip, disable, delete or weaken a failing test (no @Disabled, no loosened asserts).
    Fix the code, or stop and report.
11. Do not commit until everything in rule 9 passes. Do not touch docs/modules/INVENTORY.md.
12. Finish with a report: what changed, why, how to verify (use the module's checklist in
    docs/PHASE3_PLAN.md section 4).
```

### 1. Expense and Profit — FRONTEND prompt

```text
You are implementing the FRONTEND of the "Expense and Profit" module of SellerDesk (Phase 3).
Design doc: docs/modules/PROFIT.md (its backend is already built; read the endpoints in docs/API.md)

Task: The pages already exist (features/profit, features/expenses). Verify them against PROFIT.md sections 4, 7 and 11: summary cards, excluded-orders block with reasons, per-product margins, expenses by category, expense list with create/edit/archive (archive, never delete), permission-based menu (PROFIT_VIEW, EXPENSE_MANAGE). Fix gaps only.

Rules (all mandatory):
1. First read CLAUDE.md, docs/PHASE3_PLAN.md and the module doc named above, completely.
   Implement exactly as designed. If something in the doc is impossible or unclear, choose the
   option closest to the doc and record it in the doc's "Assumptions" section. Do not add features.
2. Multi-tenancy: shopId only from the JWT (CurrentUser / TenantContext), never from body, path or
   query (only /api/v1/platform/** may take a shop id from the path). Every tenant query includes
   shopId; every new index starts with shopId (documented TTL/platform exceptions only).
   Another shop's id -> 404, never 403.
3. Money is integer poisha (long). No double/float for money or rates.
4. Controllers return DTOs only; validate input DTOs with @Valid; all errors go through the global
   exception handler with the standard error format.
5. Secrets only from environment variables; never hardcode, log or commit them.
6. Reuse the classes listed in the doc's "Files and classes to reuse"; do not duplicate helpers.
7. Tests: unit tests for service logic; integration tests extend
   com.sellerdesk.testsupport.MongoIntegrationTestBase; tenant-owned data gets a @Nested class in
   TenantIsolationTest (assertHiddenFromOtherShop: cross-shop id -> 404 on every {id} endpoint,
   lists show only own data, shopId in body ignored, referenced ids from another shop -> 404).
8. Update docs/API.md and docs/SCHEMA.md, plus the other docs the module doc lists.
9. Run, one at a time (never two test runs in parallel):
     cd backend && .\mvnw.cmd test        (the FULL suite, not a subset)
     cd frontend && npm run typecheck && npm run lint && npm run build
   Report each result (pass/fail, test counts, failures).
10. Never skip, disable, delete or weaken a failing test (no @Disabled, no loosened asserts).
    Fix the code, or stop and report.
11. Do not commit until everything in rule 9 passes. Do not touch docs/modules/INVENTORY.md.
12. Finish with a report: what changed, why, how to verify (use the module's checklist in
    docs/PHASE3_PLAN.md section 4).

Frontend rules (in addition):
- All HTTP through frontend/src/api/client.ts (the `api` instance); never call axios directly.
- Access token only in memory (api/tokenStore.ts); never localStorage/sessionStorage.
- Errors via getApiError / fieldErrorsOf from lib/apiError.ts; switch on `code`.
- Only components from components/ui and design tokens (docs/UI.md); no raw Tailwind colors, hex
  values or gradients. A missing component goes into components/ui and the /design page first.
- Server state with TanStack Query; routes guarded with routes/RequirePermission.tsx (or an owner /
  platform-admin check as the doc says). Money shown from poisha with the existing formatter.
```

## 2. Audit log

### 2. Audit log — BACKEND prompt

```text
You are implementing the BACKEND of the "Audit log" module of SellerDesk (Phase 3).
Design doc: docs/modules/AUDIT.md

Task: Build the audit package: @Audited annotation, AuditAction enum, AuditAspect (write only after success and commit, async, never breaks or slows the main call), AuditRedactor, insert-only AuditLogRepository, AuditLog model with TTL expiresAt, owner-only paginated GET /api/v1/audit-logs. Annotate the existing service methods listed in AUDIT.md section 5 (expense, staff, shop settings, product, inventory, order, cod). Risk, subscription and platform actions are added by their own modules.

Rules (all mandatory):
1. First read CLAUDE.md, docs/PHASE3_PLAN.md and the module doc named above, completely.
   Implement exactly as designed. If something in the doc is impossible or unclear, choose the
   option closest to the doc and record it in the doc's "Assumptions" section. Do not add features.
2. Multi-tenancy: shopId only from the JWT (CurrentUser / TenantContext), never from body, path or
   query (only /api/v1/platform/** may take a shop id from the path). Every tenant query includes
   shopId; every new index starts with shopId (documented TTL/platform exceptions only).
   Another shop's id -> 404, never 403.
3. Money is integer poisha (long). No double/float for money or rates.
4. Controllers return DTOs only; validate input DTOs with @Valid; all errors go through the global
   exception handler with the standard error format.
5. Secrets only from environment variables; never hardcode, log or commit them.
6. Reuse the classes listed in the doc's "Files and classes to reuse"; do not duplicate helpers.
7. Tests: unit tests for service logic; integration tests extend
   com.sellerdesk.testsupport.MongoIntegrationTestBase; tenant-owned data gets a @Nested class in
   TenantIsolationTest (assertHiddenFromOtherShop: cross-shop id -> 404 on every {id} endpoint,
   lists show only own data, shopId in body ignored, referenced ids from another shop -> 404).
8. Update docs/API.md and docs/SCHEMA.md, plus the other docs the module doc lists.
9. Run, one at a time (never two test runs in parallel):
     cd backend && .\mvnw.cmd test        (the FULL suite, not a subset)
     cd frontend && npm run typecheck && npm run lint && npm run build
   Report each result (pass/fail, test counts, failures).
10. Never skip, disable, delete or weaken a failing test (no @Disabled, no loosened asserts).
    Fix the code, or stop and report.
11. Do not commit until everything in rule 9 passes. Do not touch docs/modules/INVENTORY.md.
12. Finish with a report: what changed, why, how to verify (use the module's checklist in
    docs/PHASE3_PLAN.md section 4).
```

### 2. Audit log — FRONTEND prompt

```text
You are implementing the FRONTEND of the "Audit log" module of SellerDesk (Phase 3).
Design doc: docs/modules/AUDIT.md (its backend is already built; read the endpoints in docs/API.md)

Task: Build the owner-only Audit log page (features/audit, api/audit.ts): table with date range, action, staff and target filters, pagination, empty/loading/error states; menu entry visible only to SHOP_OWNER.

Rules (all mandatory):
1. First read CLAUDE.md, docs/PHASE3_PLAN.md and the module doc named above, completely.
   Implement exactly as designed. If something in the doc is impossible or unclear, choose the
   option closest to the doc and record it in the doc's "Assumptions" section. Do not add features.
2. Multi-tenancy: shopId only from the JWT (CurrentUser / TenantContext), never from body, path or
   query (only /api/v1/platform/** may take a shop id from the path). Every tenant query includes
   shopId; every new index starts with shopId (documented TTL/platform exceptions only).
   Another shop's id -> 404, never 403.
3. Money is integer poisha (long). No double/float for money or rates.
4. Controllers return DTOs only; validate input DTOs with @Valid; all errors go through the global
   exception handler with the standard error format.
5. Secrets only from environment variables; never hardcode, log or commit them.
6. Reuse the classes listed in the doc's "Files and classes to reuse"; do not duplicate helpers.
7. Tests: unit tests for service logic; integration tests extend
   com.sellerdesk.testsupport.MongoIntegrationTestBase; tenant-owned data gets a @Nested class in
   TenantIsolationTest (assertHiddenFromOtherShop: cross-shop id -> 404 on every {id} endpoint,
   lists show only own data, shopId in body ignored, referenced ids from another shop -> 404).
8. Update docs/API.md and docs/SCHEMA.md, plus the other docs the module doc lists.
9. Run, one at a time (never two test runs in parallel):
     cd backend && .\mvnw.cmd test        (the FULL suite, not a subset)
     cd frontend && npm run typecheck && npm run lint && npm run build
   Report each result (pass/fail, test counts, failures).
10. Never skip, disable, delete or weaken a failing test (no @Disabled, no loosened asserts).
    Fix the code, or stop and report.
11. Do not commit until everything in rule 9 passes. Do not touch docs/modules/INVENTORY.md.
12. Finish with a report: what changed, why, how to verify (use the module's checklist in
    docs/PHASE3_PLAN.md section 4).

Frontend rules (in addition):
- All HTTP through frontend/src/api/client.ts (the `api` instance); never call axios directly.
- Access token only in memory (api/tokenStore.ts); never localStorage/sessionStorage.
- Errors via getApiError / fieldErrorsOf from lib/apiError.ts; switch on `code`.
- Only components from components/ui and design tokens (docs/UI.md); no raw Tailwind colors, hex
  values or gradients. A missing component goes into components/ui and the /design page first.
- Server state with TanStack Query; routes guarded with routes/RequirePermission.tsx (or an owner /
  platform-admin check as the doc says). Money shown from poisha with the existing formatter.
```

## 3. Customer risk

### 3. Customer risk — BACKEND prompt

```text
You are implementing the BACKEND of the "Customer risk" module of SellerDesk (Phase 3).
Design doc: docs/modules/RISK.md

Task: Build RiskCalculator (pure, configurable weights from sellerdesk.risk.*), the RiskService loader (the shop's own data only), POST /api/v1/risk/preview, GET /api/v1/customers/{id}/risk, owner-only PUT /api/v1/customers/{id}/risk-flag (@Audited), riskSnapshot on order create, and enforcement of REQUIRE_ADVANCE / BLOCKED in OrderService.create.

Rules (all mandatory):
1. First read CLAUDE.md, docs/PHASE3_PLAN.md and the module doc named above, completely.
   Implement exactly as designed. If something in the doc is impossible or unclear, choose the
   option closest to the doc and record it in the doc's "Assumptions" section. Do not add features.
2. Multi-tenancy: shopId only from the JWT (CurrentUser / TenantContext), never from body, path or
   query (only /api/v1/platform/** may take a shop id from the path). Every tenant query includes
   shopId; every new index starts with shopId (documented TTL/platform exceptions only).
   Another shop's id -> 404, never 403.
3. Money is integer poisha (long). No double/float for money or rates.
4. Controllers return DTOs only; validate input DTOs with @Valid; all errors go through the global
   exception handler with the standard error format.
5. Secrets only from environment variables; never hardcode, log or commit them.
6. Reuse the classes listed in the doc's "Files and classes to reuse"; do not duplicate helpers.
7. Tests: unit tests for service logic; integration tests extend
   com.sellerdesk.testsupport.MongoIntegrationTestBase; tenant-owned data gets a @Nested class in
   TenantIsolationTest (assertHiddenFromOtherShop: cross-shop id -> 404 on every {id} endpoint,
   lists show only own data, shopId in body ignored, referenced ids from another shop -> 404).
8. Update docs/API.md and docs/SCHEMA.md, plus the other docs the module doc lists.
9. Run, one at a time (never two test runs in parallel):
     cd backend && .\mvnw.cmd test        (the FULL suite, not a subset)
     cd frontend && npm run typecheck && npm run lint && npm run build
   Report each result (pass/fail, test counts, failures).
10. Never skip, disable, delete or weaken a failing test (no @Disabled, no loosened asserts).
    Fix the code, or stop and report.
11. Do not commit until everything in rule 9 passes. Do not touch docs/modules/INVENTORY.md.
12. Finish with a report: what changed, why, how to verify (use the module's checklist in
    docs/PHASE3_PLAN.md section 4).
```

### 3. Customer risk — FRONTEND prompt

```text
You are implementing the FRONTEND of the "Customer risk" module of SellerDesk (Phase 3).
Design doc: docs/modules/RISK.md (its backend is already built; read the endpoints in docs/API.md)

Task: Add a RiskBadge (components/ui + /design page), show live risk (debounced preview) with reasons on the order create form, risk and an owner-only flag dialog on the customer detail page, and clear messages for RISK_ADVANCE_REQUIRED and RISK_CUSTOMER_BLOCKED.

Rules (all mandatory):
1. First read CLAUDE.md, docs/PHASE3_PLAN.md and the module doc named above, completely.
   Implement exactly as designed. If something in the doc is impossible or unclear, choose the
   option closest to the doc and record it in the doc's "Assumptions" section. Do not add features.
2. Multi-tenancy: shopId only from the JWT (CurrentUser / TenantContext), never from body, path or
   query (only /api/v1/platform/** may take a shop id from the path). Every tenant query includes
   shopId; every new index starts with shopId (documented TTL/platform exceptions only).
   Another shop's id -> 404, never 403.
3. Money is integer poisha (long). No double/float for money or rates.
4. Controllers return DTOs only; validate input DTOs with @Valid; all errors go through the global
   exception handler with the standard error format.
5. Secrets only from environment variables; never hardcode, log or commit them.
6. Reuse the classes listed in the doc's "Files and classes to reuse"; do not duplicate helpers.
7. Tests: unit tests for service logic; integration tests extend
   com.sellerdesk.testsupport.MongoIntegrationTestBase; tenant-owned data gets a @Nested class in
   TenantIsolationTest (assertHiddenFromOtherShop: cross-shop id -> 404 on every {id} endpoint,
   lists show only own data, shopId in body ignored, referenced ids from another shop -> 404).
8. Update docs/API.md and docs/SCHEMA.md, plus the other docs the module doc lists.
9. Run, one at a time (never two test runs in parallel):
     cd backend && .\mvnw.cmd test        (the FULL suite, not a subset)
     cd frontend && npm run typecheck && npm run lint && npm run build
   Report each result (pass/fail, test counts, failures).
10. Never skip, disable, delete or weaken a failing test (no @Disabled, no loosened asserts).
    Fix the code, or stop and report.
11. Do not commit until everything in rule 9 passes. Do not touch docs/modules/INVENTORY.md.
12. Finish with a report: what changed, why, how to verify (use the module's checklist in
    docs/PHASE3_PLAN.md section 4).

Frontend rules (in addition):
- All HTTP through frontend/src/api/client.ts (the `api` instance); never call axios directly.
- Access token only in memory (api/tokenStore.ts); never localStorage/sessionStorage.
- Errors via getApiError / fieldErrorsOf from lib/apiError.ts; switch on `code`.
- Only components from components/ui and design tokens (docs/UI.md); no raw Tailwind colors, hex
  values or gradients. A missing component goes into components/ui and the /design page first.
- Server state with TanStack Query; routes guarded with routes/RequirePermission.tsx (or an owner /
  platform-admin check as the doc says). Money shown from poisha with the existing formatter.
```

## 4. Subscription

### 4. Subscription — BACKEND prompt

```text
You are implementing the BACKEND of the "Subscription" module of SellerDesk (Phase 3).
Design doc: docs/modules/SUBSCRIPTION.md

Task: Build the subscription package: plans and limits from configuration, subscriptions / subscription_usage / plan_requests collections, PlanLimitGuard wired into OrderService.create, product create/unarchive and staff invite, PaymentGateway with MockPaymentGateway, owner upgrade requests, SubscriptionJobs expiry with per-shop SystemActorScope, SubscriptionMigrations for existing shops, subscription created at shop registration, 402 PLAN_LIMIT_REACHED.

Rules (all mandatory):
1. First read CLAUDE.md, docs/PHASE3_PLAN.md and the module doc named above, completely.
   Implement exactly as designed. If something in the doc is impossible or unclear, choose the
   option closest to the doc and record it in the doc's "Assumptions" section. Do not add features.
2. Multi-tenancy: shopId only from the JWT (CurrentUser / TenantContext), never from body, path or
   query (only /api/v1/platform/** may take a shop id from the path). Every tenant query includes
   shopId; every new index starts with shopId (documented TTL/platform exceptions only).
   Another shop's id -> 404, never 403.
3. Money is integer poisha (long). No double/float for money or rates.
4. Controllers return DTOs only; validate input DTOs with @Valid; all errors go through the global
   exception handler with the standard error format.
5. Secrets only from environment variables; never hardcode, log or commit them.
6. Reuse the classes listed in the doc's "Files and classes to reuse"; do not duplicate helpers.
7. Tests: unit tests for service logic; integration tests extend
   com.sellerdesk.testsupport.MongoIntegrationTestBase; tenant-owned data gets a @Nested class in
   TenantIsolationTest (assertHiddenFromOtherShop: cross-shop id -> 404 on every {id} endpoint,
   lists show only own data, shopId in body ignored, referenced ids from another shop -> 404).
8. Update docs/API.md and docs/SCHEMA.md, plus the other docs the module doc lists.
9. Run, one at a time (never two test runs in parallel):
     cd backend && .\mvnw.cmd test        (the FULL suite, not a subset)
     cd frontend && npm run typecheck && npm run lint && npm run build
   Report each result (pass/fail, test counts, failures).
10. Never skip, disable, delete or weaken a failing test (no @Disabled, no loosened asserts).
    Fix the code, or stop and report.
11. Do not commit until everything in rule 9 passes. Do not touch docs/modules/INVENTORY.md.
12. Finish with a report: what changed, why, how to verify (use the module's checklist in
    docs/PHASE3_PLAN.md section 4).
```

### 4. Subscription — FRONTEND prompt

```text
You are implementing the FRONTEND of the "Subscription" module of SellerDesk (Phase 3).
Design doc: docs/modules/SUBSCRIPTION.md (its backend is already built; read the endpoints in docs/API.md)

Task: Build the Plan page (current plan, usage meters, plan comparison, upgrade request with mock payment, request history), a global PLAN_LIMIT_REACHED alert with an upgrade link, and the over-limit banner after a downgrade.

Rules (all mandatory):
1. First read CLAUDE.md, docs/PHASE3_PLAN.md and the module doc named above, completely.
   Implement exactly as designed. If something in the doc is impossible or unclear, choose the
   option closest to the doc and record it in the doc's "Assumptions" section. Do not add features.
2. Multi-tenancy: shopId only from the JWT (CurrentUser / TenantContext), never from body, path or
   query (only /api/v1/platform/** may take a shop id from the path). Every tenant query includes
   shopId; every new index starts with shopId (documented TTL/platform exceptions only).
   Another shop's id -> 404, never 403.
3. Money is integer poisha (long). No double/float for money or rates.
4. Controllers return DTOs only; validate input DTOs with @Valid; all errors go through the global
   exception handler with the standard error format.
5. Secrets only from environment variables; never hardcode, log or commit them.
6. Reuse the classes listed in the doc's "Files and classes to reuse"; do not duplicate helpers.
7. Tests: unit tests for service logic; integration tests extend
   com.sellerdesk.testsupport.MongoIntegrationTestBase; tenant-owned data gets a @Nested class in
   TenantIsolationTest (assertHiddenFromOtherShop: cross-shop id -> 404 on every {id} endpoint,
   lists show only own data, shopId in body ignored, referenced ids from another shop -> 404).
8. Update docs/API.md and docs/SCHEMA.md, plus the other docs the module doc lists.
9. Run, one at a time (never two test runs in parallel):
     cd backend && .\mvnw.cmd test        (the FULL suite, not a subset)
     cd frontend && npm run typecheck && npm run lint && npm run build
   Report each result (pass/fail, test counts, failures).
10. Never skip, disable, delete or weaken a failing test (no @Disabled, no loosened asserts).
    Fix the code, or stop and report.
11. Do not commit until everything in rule 9 passes. Do not touch docs/modules/INVENTORY.md.
12. Finish with a report: what changed, why, how to verify (use the module's checklist in
    docs/PHASE3_PLAN.md section 4).

Frontend rules (in addition):
- All HTTP through frontend/src/api/client.ts (the `api` instance); never call axios directly.
- Access token only in memory (api/tokenStore.ts); never localStorage/sessionStorage.
- Errors via getApiError / fieldErrorsOf from lib/apiError.ts; switch on `code`.
- Only components from components/ui and design tokens (docs/UI.md); no raw Tailwind colors, hex
  values or gradients. A missing component goes into components/ui and the /design page first.
- Server state with TanStack Query; routes guarded with routes/RequirePermission.tsx (or an owner /
  platform-admin check as the doc says). Money shown from poisha with the existing formatter.
```

## 5. Platform admin

### 5. Platform admin — BACKEND prompt

```text
You are implementing the BACKEND of the "Platform admin" module of SellerDesk (Phase 3).
Design doc: docs/modules/PLATFORM.md

Task: Build PlatformAdminSeeder (idempotent, from PLATFORM_ADMIN_EMAIL / PLATFORM_ADMIN_PASSWORD, never logs the password, warns and skips if missing), the /api/v1/platform/** controllers (shop list/detail, suspend/activate, change plan, plan request approve/reject, stats, audit logs) fenced by the URL rule and @PreAuthorize, shop suspension checks at login, refresh and in JwtAuthenticationFilter, every action @Audited, and tests proving every platform route returns 403 for every shop role.

Rules (all mandatory):
1. First read CLAUDE.md, docs/PHASE3_PLAN.md and the module doc named above, completely.
   Implement exactly as designed. If something in the doc is impossible or unclear, choose the
   option closest to the doc and record it in the doc's "Assumptions" section. Do not add features.
2. Multi-tenancy: shopId only from the JWT (CurrentUser / TenantContext), never from body, path or
   query (only /api/v1/platform/** may take a shop id from the path). Every tenant query includes
   shopId; every new index starts with shopId (documented TTL/platform exceptions only).
   Another shop's id -> 404, never 403.
3. Money is integer poisha (long). No double/float for money or rates.
4. Controllers return DTOs only; validate input DTOs with @Valid; all errors go through the global
   exception handler with the standard error format.
5. Secrets only from environment variables; never hardcode, log or commit them.
6. Reuse the classes listed in the doc's "Files and classes to reuse"; do not duplicate helpers.
7. Tests: unit tests for service logic; integration tests extend
   com.sellerdesk.testsupport.MongoIntegrationTestBase; tenant-owned data gets a @Nested class in
   TenantIsolationTest (assertHiddenFromOtherShop: cross-shop id -> 404 on every {id} endpoint,
   lists show only own data, shopId in body ignored, referenced ids from another shop -> 404).
8. Update docs/API.md and docs/SCHEMA.md, plus the other docs the module doc lists.
9. Run, one at a time (never two test runs in parallel):
     cd backend && .\mvnw.cmd test        (the FULL suite, not a subset)
     cd frontend && npm run typecheck && npm run lint && npm run build
   Report each result (pass/fail, test counts, failures).
10. Never skip, disable, delete or weaken a failing test (no @Disabled, no loosened asserts).
    Fix the code, or stop and report.
11. Do not commit until everything in rule 9 passes. Do not touch docs/modules/INVENTORY.md.
12. Finish with a report: what changed, why, how to verify (use the module's checklist in
    docs/PHASE3_PLAN.md section 4).
```

### 5. Platform admin — FRONTEND prompt

```text
You are implementing the FRONTEND of the "Platform admin" module of SellerDesk (Phase 3).
Design doc: docs/modules/PLATFORM.md (its backend is already built; read the endpoints in docs/API.md)

Task: Build the platform area (features/platform) with its own layout for PLATFORM_ADMIN: shops table and detail, suspend/activate with reason, change plan, plan request queue, stats cards, platform audit view; handle SHOP_SUSPENDED for shop users (logout with a message).

Rules (all mandatory):
1. First read CLAUDE.md, docs/PHASE3_PLAN.md and the module doc named above, completely.
   Implement exactly as designed. If something in the doc is impossible or unclear, choose the
   option closest to the doc and record it in the doc's "Assumptions" section. Do not add features.
2. Multi-tenancy: shopId only from the JWT (CurrentUser / TenantContext), never from body, path or
   query (only /api/v1/platform/** may take a shop id from the path). Every tenant query includes
   shopId; every new index starts with shopId (documented TTL/platform exceptions only).
   Another shop's id -> 404, never 403.
3. Money is integer poisha (long). No double/float for money or rates.
4. Controllers return DTOs only; validate input DTOs with @Valid; all errors go through the global
   exception handler with the standard error format.
5. Secrets only from environment variables; never hardcode, log or commit them.
6. Reuse the classes listed in the doc's "Files and classes to reuse"; do not duplicate helpers.
7. Tests: unit tests for service logic; integration tests extend
   com.sellerdesk.testsupport.MongoIntegrationTestBase; tenant-owned data gets a @Nested class in
   TenantIsolationTest (assertHiddenFromOtherShop: cross-shop id -> 404 on every {id} endpoint,
   lists show only own data, shopId in body ignored, referenced ids from another shop -> 404).
8. Update docs/API.md and docs/SCHEMA.md, plus the other docs the module doc lists.
9. Run, one at a time (never two test runs in parallel):
     cd backend && .\mvnw.cmd test        (the FULL suite, not a subset)
     cd frontend && npm run typecheck && npm run lint && npm run build
   Report each result (pass/fail, test counts, failures).
10. Never skip, disable, delete or weaken a failing test (no @Disabled, no loosened asserts).
    Fix the code, or stop and report.
11. Do not commit until everything in rule 9 passes. Do not touch docs/modules/INVENTORY.md.
12. Finish with a report: what changed, why, how to verify (use the module's checklist in
    docs/PHASE3_PLAN.md section 4).

Frontend rules (in addition):
- All HTTP through frontend/src/api/client.ts (the `api` instance); never call axios directly.
- Access token only in memory (api/tokenStore.ts); never localStorage/sessionStorage.
- Errors via getApiError / fieldErrorsOf from lib/apiError.ts; switch on `code`.
- Only components from components/ui and design tokens (docs/UI.md); no raw Tailwind colors, hex
  values or gradients. A missing component goes into components/ui and the /design page first.
- Server state with TanStack Query; routes guarded with routes/RequirePermission.tsx (or an owner /
  platform-admin check as the doc says). Money shown from poisha with the existing formatter.
```

## 6. Realtime

### 6. Realtime — BACKEND prompt

```text
You are implementing the BACKEND of the "Realtime" module of SellerDesk (Phase 3).
Design doc: docs/modules/REALTIME.md

Task: Build plain WebSocket realtime: POST /api/v1/realtime/ticket (one-time, 30 s), /ws/events with origin check and auth by first message, ShopSessionRegistry keyed by the server-side shopId, RealtimeEvent published by the services listed in the doc and sent after commit only, permission filtering, ping, 60 s revocation sweep, 15 min maximum session age.

Rules (all mandatory):
1. First read CLAUDE.md, docs/PHASE3_PLAN.md and the module doc named above, completely.
   Implement exactly as designed. If something in the doc is impossible or unclear, choose the
   option closest to the doc and record it in the doc's "Assumptions" section. Do not add features.
2. Multi-tenancy: shopId only from the JWT (CurrentUser / TenantContext), never from body, path or
   query (only /api/v1/platform/** may take a shop id from the path). Every tenant query includes
   shopId; every new index starts with shopId (documented TTL/platform exceptions only).
   Another shop's id -> 404, never 403.
3. Money is integer poisha (long). No double/float for money or rates.
4. Controllers return DTOs only; validate input DTOs with @Valid; all errors go through the global
   exception handler with the standard error format.
5. Secrets only from environment variables; never hardcode, log or commit them.
6. Reuse the classes listed in the doc's "Files and classes to reuse"; do not duplicate helpers.
7. Tests: unit tests for service logic; integration tests extend
   com.sellerdesk.testsupport.MongoIntegrationTestBase; tenant-owned data gets a @Nested class in
   TenantIsolationTest (assertHiddenFromOtherShop: cross-shop id -> 404 on every {id} endpoint,
   lists show only own data, shopId in body ignored, referenced ids from another shop -> 404).
8. Update docs/API.md and docs/SCHEMA.md, plus the other docs the module doc lists.
9. Run, one at a time (never two test runs in parallel):
     cd backend && .\mvnw.cmd test        (the FULL suite, not a subset)
     cd frontend && npm run typecheck && npm run lint && npm run build
   Report each result (pass/fail, test counts, failures).
10. Never skip, disable, delete or weaken a failing test (no @Disabled, no loosened asserts).
    Fix the code, or stop and report.
11. Do not commit until everything in rule 9 passes. Do not touch docs/modules/INVENTORY.md.
12. Finish with a report: what changed, why, how to verify (use the module's checklist in
    docs/PHASE3_PLAN.md section 4).
```

### 6. Realtime — FRONTEND prompt

```text
You are implementing the FRONTEND of the "Realtime" module of SellerDesk (Phase 3).
Design doc: docs/modules/REALTIME.md (its backend is already built; read the endpoints in docs/API.md)

Task: Build lib/realtime.ts and api/realtime.ts: ticket, connect, auth message, query invalidation per event type, reconnect with exponential backoff and jitter, polling fallback (30 s) while disconnected, connection indicator in the layout, Vite proxy for /ws.

Rules (all mandatory):
1. First read CLAUDE.md, docs/PHASE3_PLAN.md and the module doc named above, completely.
   Implement exactly as designed. If something in the doc is impossible or unclear, choose the
   option closest to the doc and record it in the doc's "Assumptions" section. Do not add features.
2. Multi-tenancy: shopId only from the JWT (CurrentUser / TenantContext), never from body, path or
   query (only /api/v1/platform/** may take a shop id from the path). Every tenant query includes
   shopId; every new index starts with shopId (documented TTL/platform exceptions only).
   Another shop's id -> 404, never 403.
3. Money is integer poisha (long). No double/float for money or rates.
4. Controllers return DTOs only; validate input DTOs with @Valid; all errors go through the global
   exception handler with the standard error format.
5. Secrets only from environment variables; never hardcode, log or commit them.
6. Reuse the classes listed in the doc's "Files and classes to reuse"; do not duplicate helpers.
7. Tests: unit tests for service logic; integration tests extend
   com.sellerdesk.testsupport.MongoIntegrationTestBase; tenant-owned data gets a @Nested class in
   TenantIsolationTest (assertHiddenFromOtherShop: cross-shop id -> 404 on every {id} endpoint,
   lists show only own data, shopId in body ignored, referenced ids from another shop -> 404).
8. Update docs/API.md and docs/SCHEMA.md, plus the other docs the module doc lists.
9. Run, one at a time (never two test runs in parallel):
     cd backend && .\mvnw.cmd test        (the FULL suite, not a subset)
     cd frontend && npm run typecheck && npm run lint && npm run build
   Report each result (pass/fail, test counts, failures).
10. Never skip, disable, delete or weaken a failing test (no @Disabled, no loosened asserts).
    Fix the code, or stop and report.
11. Do not commit until everything in rule 9 passes. Do not touch docs/modules/INVENTORY.md.
12. Finish with a report: what changed, why, how to verify (use the module's checklist in
    docs/PHASE3_PLAN.md section 4).

Frontend rules (in addition):
- All HTTP through frontend/src/api/client.ts (the `api` instance); never call axios directly.
- Access token only in memory (api/tokenStore.ts); never localStorage/sessionStorage.
- Errors via getApiError / fieldErrorsOf from lib/apiError.ts; switch on `code`.
- Only components from components/ui and design tokens (docs/UI.md); no raw Tailwind colors, hex
  values or gradients. A missing component goes into components/ui and the /design page first.
- Server state with TanStack Query; routes guarded with routes/RequirePermission.tsx (or an owner /
  platform-admin check as the doc says). Money shown from poisha with the existing formatter.
```
