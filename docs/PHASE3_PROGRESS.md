# Phase 3 Implementation Progress

Updated after each module step so any session can resume cleanly from the last completed state.

## Module Checklist

| # | Module | Doc | Backend | Tests | Frontend | Checks (BE + FE) | Commit | Pushed | Notes |
|---|--------|-----|---------|-------|----------|------------------|--------|--------|-------|
| 1 | PROFIT | `docs/modules/PROFIT.md` | Done | Done | Done | BE 1068/1068, FE pass | Done | Done | Added `ProfitCalculatorTest.shortHandCheckExample` (227,400 poisha) and updated `docs/SCOPE.md` |
| 2 | AUDIT | `docs/modules/AUDIT.md` | Done | Done | Done | BE 1087/1087, FE pass | Done | Done | Used `spring-boot-starter-aspectj` (Boot 4.1.2); added `@Audited` `condition`/`@Repeatable` |
| 3 | RISK | `docs/modules/RISK.md` | In progress | Pending | Pending | Pending | Pending | Pending | |
| 4 | SUBSCRIPTION | `docs/modules/SUBSCRIPTION.md` | Pending | Pending | Pending | Pending | Pending | Pending | |
| 5 | PLATFORM | `docs/modules/PLATFORM.md` | Pending | Pending | Pending | Pending | Pending | Pending | |
| 6 | REALTIME | `docs/modules/REALTIME.md` | Pending | Pending | Pending | Pending | Pending | Pending | |

## Deviations & Root-Cause Log

- **PROFIT**: Existing `com.sellerdesk.expense`, `com.sellerdesk.profit`, `features/profit`, and `features/expenses` matched `docs/modules/PROFIT.md` §11 except `ProfitCalculatorTest` lacked the §11.1 short hand-check test (`netProfit = 227400` poisha) and `docs/SCOPE.md` still listed `Expenses` as out of scope. Both were added/updated.
- **AUDIT**: Spring Boot 4.1.2 replaced `spring-boot-starter-aop` with `spring-boot-starter-aspectj`. Added optional `condition`, `shopId`, and `@Repeatable` on `@Audited` so multi-outcome methods (`StaffService.changeStatus`, `ProductService.updateVariant`, etc.) log distinct actions cleanly and idempotent replays (`ExpenseService.create`, `SettlementService.create`) are not double-logged. Added `name` to `AppUserDetails` (keeping the 8-arg constructor) so `AuditAspect` reads `actorName` from the cached user without an extra DB query.

## Next Action

- Implement RISK (`docs/modules/RISK.md`) backend and frontend.
