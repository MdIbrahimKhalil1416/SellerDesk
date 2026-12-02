# Phase 3 — Implementation plan

Written 2026-12-03 for the implementing coding agent. Each module has a design doc in
`docs/modules/`; implement **exactly** as designed there. Ready-to-paste prompts:
`docs/AGENT_PROMPTS.md`.

## 1. Order and dependencies

| Step | Module | Doc | Depends on | Why this position |
|------|--------|-----|------------|-------------------|
| 1 | Expense and Profit (verify / gap-fix) | `modules/PROFIT.md` | — | Already built; confirm it matches §11 and the hand-check before new work |
| 2 | Audit log | `modules/AUDIT.md` | — | Risk, Subscription and Platform all add `@Audited` actions |
| 3 | Customer risk | `modules/RISK.md` | Audit | Small, shop-only; uses `@Audited` for flags |
| 4 | Subscription | `modules/SUBSCRIPTION.md` | Audit | Platform needs plans, requests and the expiry job |
| 5 | Platform admin | `modules/PLATFORM.md` | Audit, Subscription | Approves upgrades, changes plans, reads audit logs |
| 6 | Realtime | `modules/REALTIME.md` | (Platform for the suspension close code) | Independent of data model; last so events cover all new flows |

Each step = backend first (with tests), then frontend, then docs (`API.md`, `SCHEMA.md`, and the
other docs the module lists). One module is finished before the next starts. Never run two test
runs at the same time.

## 2. New environment variables

| Module | Variable | Required? | Local `.env` | Render |
|--------|----------|-----------|--------------|--------|
| Profit | none | — | — | — |
| Audit | `AUDIT_ENABLED` | optional (default `true`) | not needed | not needed |
| Audit | `AUDIT_RETENTION` | optional (default `P365D`) | not needed | optional |
| Risk | none (tuning via `application.yml`) | — | — | — |
| Subscription | `SUBSCRIPTION_JOBS_ENABLED` | optional (default `true`) | not needed | not needed |
| Subscription | `SUBSCRIPTION_PAYMENT_PROVIDER` | optional (default `MOCK`, only value) | not needed | not needed |
| Platform | `PLATFORM_ADMIN_EMAIL` | optional; without it no admin exists | **add** to test the admin | **add** |
| Platform | `PLATFORM_ADMIN_PASSWORD` | optional, **secret**, ≥ 12 chars | **add** | **add** (secret) |
| Realtime | `REALTIME_ENABLED` | optional (default `true`) | not needed | not needed |
| Realtime | `REALTIME_ALLOWED_ORIGINS` | optional (default `APP_URL`) | add `http://localhost:5173` if `APP_URL` differs from the Vite origin | not needed (same origin) |

Secrets only in env variables, never in `application*.yml` defaults, never committed. Update
`docs/DEPLOYMENT.md` and `ARCHITECTURE.md` env tables when a variable is added. Add placeholders
(names, no values) to `.env.example` if it exists.

## 3. Definition of done (every module)

1. Implemented as the module doc says; any deviation written into the doc's "Assumptions".
2. Unit tests for service logic; integration tests; a `@Nested` class in `TenantIsolationTest` for
   tenant-owned data (cross-shop id → `404`, lists only own data, `shopId` in body ignored).
3. `cd backend && .\mvnw.cmd test` — **all** tests pass (report counts).
4. `cd frontend && npm run typecheck`, `npm run lint`, `npm run build` — all pass.
5. `docs/API.md`, `docs/SCHEMA.md` and the docs listed in the module doc updated.
6. Only then commit (one commit per module, or backend and frontend separately).

## 4. How I verify manually (per module)

Start backend and frontend locally, log in as a shop owner, keep a second browser (private window)
logged in as a staff member of the same shop and a third as an owner of **another** shop.

### 4.1 Profit
- [ ] Create the `PROFIT.md` §11.1 hand-check data (or §9.1) and open Profit for the range: net
      profit matches by hand.
- [ ] An order whose variant has no cost price appears under "not included: cost unknown", not as
      cost 0.
- [ ] Archive an expense → totals drop at once; archived list still shows it.
- [ ] Moderator cannot open Profit or Expenses (`403` / hidden menu); accountant can.
- [ ] Other shop sees none of these numbers.

### 4.2 Audit
- [ ] Archive an expense, cancel an order, change a staff role → three entries in Audit log, newest
      first, with your name.
- [ ] A failing action (e.g. cancel an already delivered order) → no entry.
- [ ] Staff member cannot open the audit page (`403`).
- [ ] No entry shows a password, token or OTP (try a password change / reset).
- [ ] The action itself feels as fast as before.

### 4.3 Risk
- [ ] New order for a customer with several returned orders → HIGH badge with readable reasons.
- [ ] Owner sets "require advance" → order without advance rejected with a clear message; with
      advance ≥ delivery charge it works. "Blocked" → rejected.
- [ ] Staff cannot change the flag; the change appears in Audit log.
- [ ] Same phone number used in the other shop shows a fresh customer there.

### 4.4 Subscription
- [ ] Settings → Plan shows FREE, limits and usage.
- [ ] With a low test limit, create orders until the limit → clear "upgrade" message, no order
      written.
- [ ] Request STARTER (mock payment) → status "waiting for approval".
- [ ] After platform approval (4.5) the limit is higher and the period end is shown.
- [ ] Set `currentPeriodEnd` in the past (DB) and trigger the job (or wait) → back to FREE, data
      still there, creating above the limit blocked.

### 4.5 Platform
- [ ] Set `PLATFORM_ADMIN_EMAIL`/`PASSWORD`, restart → admin exists; restart again → still one;
      the password does not appear in the logs.
- [ ] Unset them, restart → warning in the log, app runs.
- [ ] Admin logs in → platform layout; shop list, detail, stats load.
- [ ] Suspend a shop → its logged-in users are logged out on the next request; login shows
      "suspended". Activate → login works.
- [ ] Approve the upgrade from 4.4. Every action appears in the platform audit view.
- [ ] Shop owner calling `/api/v1/platform/shops` (browser devtools) → `403`.

### 4.6 Realtime
- [ ] Two browsers of the same shop: create an order in one → the other's order list updates
      within ~1 s without refresh.
- [ ] Other shop's browser does not update.
- [ ] Devtools → Network → WS: URL has no token or ticket; first message is `auth`.
- [ ] Stop the backend → indicator shows offline, pages poll every 30 s; start it → reconnects.
- [ ] Suspend the shop (platform) → socket closes, user logged out.

## 5. Assumptions for the plan

1. Profit is already built (commit `d492074`); step 1 only verifies and fills gaps.
2. Audit comes first because three later modules need `@Audited`.
3. One backend instance on Render stays true for all of Phase 3.
4. `docs/modules/INVENTORY.md` has local, uncommitted edits by the developer and is not part of
   Phase 3; do not touch it.
