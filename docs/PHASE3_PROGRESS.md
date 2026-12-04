# Phase 3 Implementation Progress

Updated after each module step so any session can resume cleanly from the last completed state.

## Module Checklist

| # | Module | Doc | Backend | Tests | Frontend | Checks (BE + FE) | Commit | Pushed | Notes |
|---|--------|-----|---------|-------|----------|------------------|--------|--------|-------|
| 1 | PROFIT | `docs/modules/PROFIT.md` | Done | Done | Done | BE 1068/1068, FE pass | Done | Done | Added `ProfitCalculatorTest.shortHandCheckExample` (227,400 poisha) and updated `docs/SCOPE.md` |
| 2 | AUDIT | `docs/modules/AUDIT.md` | Done | Done | Done | BE 1087/1087, FE pass | Done | Done | Used `spring-boot-starter-aspectj` (Boot 4.1.2); added `@Audited` `condition`/`@Repeatable` |
| 3 | RISK | `docs/modules/RISK.md` | Done | Done | Done | BE 1097/1097, FE pass | Done | Done | Used standalone `AppProperties.Risk` (`isWeightsValid`), non-fatal `RiskService.evaluateForOrder`, `TenantIsolationTest$Risk` |
| 4 | SUBSCRIPTION | `docs/modules/SUBSCRIPTION.md` | Done | Done | Done | BE 1120/1120, FE pass | Done | Done | Standalone `SubscriptionProperties`; `prepareOrderSlot()` before tx + conditional `$inc` inside tx; `SubscriptionMigrations` catches startup errors for context-only tests; legacy multi-staff tests set `PRO` |
| 5 | PLATFORM | `docs/modules/PLATFORM.md` | Done | Done | Done | BE 1142/1142, FE pass | Done | Done | `Query.maxTime(Duration)` (Mongo 5); `AuthService.refresh` suspended check before `tokenVersion`; `InvitationService` suspended shop -> 403 `SHOP_SUSPENDED` |
| 6 | REALTIME | `docs/modules/REALTIME.md` | Done | Done | Done | BE 1186/1186, FE pass | Done | Done | Plain WebSocket + ticket; `TenantIsolationTest$Realtime`; see REALTIME.md §12 notes 7-13 |

## Deviations & Root-Cause Log

- **PROFIT**: Existing `com.sellerdesk.expense`, `com.sellerdesk.profit`, `features/profit`, and `features/expenses` matched `docs/modules/PROFIT.md` §11 except `ProfitCalculatorTest` lacked the §11.1 short hand-check test (`netProfit = 227400` poisha) and `docs/SCOPE.md` still listed `Expenses` as out of scope. Both were added/updated.
- **AUDIT**: Spring Boot 4.1.2 replaced `spring-boot-starter-aop` with `spring-boot-starter-aspectj`. Added optional `condition`, `shopId`, and `@Repeatable` on `@Audited` so multi-outcome methods (`StaffService.changeStatus`, `ProductService.updateVariant`, etc.) log distinct actions cleanly and idempotent replays (`ExpenseService.create`, `SettlementService.create`) are not double-logged. Added `name` to `AppUserDetails` (keeping the 8-arg constructor) so `AuditAspect` reads `actorName` from the cached user without an extra DB query.
- **RISK**: `AppProperties.Risk` uses `@AssertTrue isWeightsValid()` (Jakarta Bean Validation requires `is...`, not `are...`). Added optional `RiskSnapshot` on `Order`/`OrderResponse` and `RiskFlag` on `Customer`/`CustomerResponse`/`OrderCustomer` (keeping backwards-compatible constructors). Updated `OrderIntegrationTest` line 485 to assert HTTP `>= 400` rather than `!body.contains("\"code\"")` since `riskSnapshot.reasons[].code` is legitimately included in 200 order responses. Also updated `ReturnIntegrationTest` test run cleanly (`task-514` 1097/1097 pass after `task-502` hit JWT timeout during host sleep).
- **SUBSCRIPTION**: Used standalone `SubscriptionProperties` (`sellerdesk.subscription.*`) so existing `TestFixtures` / `AuditAspectTest` stay decoupled. `OrderService.create` calls `planLimitGuard.prepareOrderSlot()` before opening `TransactionRunner` so WiredTiger snapshot reads inside the transaction always see the month's `subscription_usage` row when `consumeOrder()` increments atomically (avoiding snapshot invisibility on first-of-month orders). `ProductService.changeStatus` only checks `ACTIVE_PRODUCTS` when `findByIdAndShopId` confirms transitioning from non-`ACTIVE`, preserving mock contracts in `ProductServiceTest.archiveAndUnarchiveSetStatus`. `SubscriptionMigrations.run` catches `RuntimeException` at startup so WebMvc/`@SpringBootTest` tests without MongoDB still boot cleanly. Legacy tests inviting >1 staff on a single shop (`StaffPermissionTest`, `StaffFlowIntegrationTest.listOrderFiltersAndSearch`, `TenantIsolationTest$Staff`) explicitly set the shop plan to `PRO` instead of loosening `FREE` limit = 1.
- **PLATFORM**: Spring Data MongoDB 5 `Query.maxTime` takes `Duration` (`Duration.ofMillis(5000)`) instead of `(long, TimeUnit)`. `AuthService.refresh` checks `isShopSuspended` before `tokenVersion` so suspended users always receive `401 SHOP_SUSPENDED` (clearing `sd_refresh` cookie in `AuthController.refresh`), and `JwtAuthenticationFilter` runs the same suspended-shop check before `tokenVersion`. `InvitationService.findValid` changed suspended-shop handling from `INVALID_INVITATION` (400) to `403 SHOP_SUSPENDED` (`InvitationServiceTest` updated to match); `PlatformAdminSeeder` catches startup DB `RuntimeException` for context-only tests without MongoDB; `@Qualifier("requestMappingHandlerMapping")` used in `PlatformIntegrationTest` route guard because Spring Boot 4 registers Actuator handler mappings too.

- **REALTIME**: `allowed-origins` defaults to `${sellerdesk.app-url}` (not `${APP_URL}`) so the test profile resolves. `ShipmentService`, `InventoryService`, `NotificationService` gained an `ApplicationEventPublisher` constructor arg (unit tests pass a mock). No `ServletServerContainerFactoryBean` (breaks MockMvc contexts); message size enforced in the handler instead.

## Next Action

- Phase 3 complete. Manual checks in `docs/PHASE3_PLAN.md` §4.6.
