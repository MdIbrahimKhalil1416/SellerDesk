# Realtime (WebSocket) module — Design (Phase 3)

Status: **built** (2026-12-04). In scope (`SCOPE.md`). Deviations are listed in §12 (Assumptions).

Related: `SECURITY.md` §2 and §6 (tokens, same origin), `DEPLOYMENT.md` (Render, Docker),
`NOTIFICATIONS.md` (frontend polls `unread-count` today), `PLATFORM.md` (suspension).

---

## 1. Purpose

When one staff member creates or changes an order, shipment, return or notification, other people
of **the same shop** see it within about a second, without pressing refresh. The WebSocket only
sends **small "something changed" signals**; the browser then refetches through the normal REST API,
which keeps every permission and tenant check in one place.

## 2. Recommendation: plain WebSocket, not STOMP

| | STOMP + simple broker | **Plain WebSocket + in-memory session registry (chosen)** |
|-|-----------------------|-----------------------------------------------------------|
| Who picks the destination | client sends `SUBSCRIBE /topic/...`; server must validate every subscribe | **server only**: a session is put in its shop's group at connect; the client cannot subscribe to anything |
| Dependencies | `spring-boot-starter-websocket` + STOMP client in the browser | `spring-boot-starter-websocket`; browser built-in `WebSocket` |
| Features we need | topics, user queues (unused) | one group per shop, one-way push |
| Risk | a wrong destination check leaks another shop's events | no client-controlled routing at all |

The "broker" is a `ShopSessionRegistry` (`ConcurrentHashMap<shopId, Set<Session>>`) in memory. This
is correct for **one Render instance** (`DEPLOYMENT.md`). With two or more instances, events must be
fanned out (Redis pub/sub or MongoDB change streams); out of scope, noted in §12.

## 3. Connection and authentication (one-time ticket)

JWTs never go in URLs, query strings, headers of the upgrade request or logs.

1. Browser calls `POST /api/v1/realtime/ticket` with its normal `Authorization: Bearer` header.
2. Server creates a ticket: 32 random bytes (`SecureRandom`), base64url. Stores in a Caffeine cache
   `realtimeTickets` (TTL **30 s**, max 10,000): `ticket → {userId, shopId, role, permissions,
   tokenVersion}` (all taken from the authenticated request, `shopId` from `CurrentUser`).
   Response `{ticket, expiresInSeconds: 30}`.
3. Browser opens `wss://<app-host>/ws/events` (no query string).
4. Handshake interceptor checks the `Origin` header against `sellerdesk.realtime.allowed-origins`
   (default = `APP_URL`); mismatch → `403`, no upgrade.
5. First client message within **5 s** must be `{"type":"auth","ticket":"..."}`. Server
   `cache.asMap().remove(ticket)` (one-time: a second use finds nothing). Missing, expired, unknown or
   late → close with code `4401`.
6. Server re-loads the user: `ACTIVE`, same `tokenVersion`, shop `ACTIVE` (`PLATFORM.md`); else
   `4401` / `4403 SHOP_SUSPENDED`. `PLATFORM_ADMIN` (no shop) → `4403`.
7. Session attributes `shopId`, `userId`, `permissions` are set **from the ticket record on the
   server**; the session joins `ShopSessionRegistry[shopId]`. Server replies `{"type":"ready"}`.

Any other client message after `auth` is ignored (except `{"type":"ping"}` → `pong`). The ticket
value is never logged; log lines use the session id only.

## 4. Events

Published by services as Spring events, delivered **after commit only**:

```java
public record RealtimeEvent(String shopId, RealtimeEventType type, String entityId) {}
// published with ApplicationEventPublisher inside the service, shopId from TenantContext
@TransactionalEventListener(phase = AFTER_COMMIT, fallbackExecution = true)
@Async("realtimeExecutor")
void on(RealtimeEvent e) { registry.send(e); }
```

`fallbackExecution = true` covers services that commit through `TransactionRunner` before
publishing. A rolled-back write never sends an event. Publish **after** the `TransactionRunner.run`
call returns if the service publishes outside a Spring-managed transaction.

| `type` | Sent when | Required permission | Frontend action |
|--------|-----------|---------------------|-----------------|
| `ORDER_CHANGED` | order created, edited, status changed | `ORDER_VIEW` | invalidate `["orders"]`, `["order", id]`, dashboard |
| `SHIPMENT_CHANGED` | shipment booked / status from courier | `ORDER_VIEW` | invalidate `["shipments"]`, `["order", orderId]` |
| `RETURN_CHANGED` | return created / received / closed | `RETURN_VIEW` | invalidate `["returns"]` |
| `STOCK_CHANGED` | stock movement | `STOCK_VIEW` | invalidate `["inventory"]`, `["products"]` |
| `NOTIFICATION_CREATED` | notification inserted | the notification's `requiredPermission` | invalidate `["notifications","unread-count"]` |

Payload (≤ 200 bytes, no personal data, no money, no names):

```json
{"type":"ORDER_CHANGED","id":"6745b2...","at":"2026-12-03T10:15:00Z"}
```

`registry.send` sends only to sessions in `registry[e.shopId()]` whose permissions include the
required one. Webhooks and jobs publish with `shopId` from `SystemActorScope`/`TenantContext` (same
rule). Debounce: at most one event per `(shopId, type, id)` per 500 ms (bulk status changes send one
`ORDER_CHANGED` with `id: null` = "many changed").

## 5. Session lifetime and revocation

- Server pings every **25 s** (keeps Render's proxy and mobile networks from closing idle sockets);
  a session with no pong for 60 s is closed.
- Every **60 s** a sweep re-checks each session's user (`status`, `tokenVersion`) and shop
  (`status`) using the cached loader; a change → close `4401` (logout, permission change, staff
  disabled) or `4403` (shop suspended).
- Maximum session age **15 min** (= access token TTL). Server closes with `4000 RENEW`; the client
  fetches a new ticket (refreshing its access token first if needed) and reconnects immediately.
- Max 5 sessions per user, 200 per shop; older sessions are closed first.

## 6. Frontend behaviour

`lib/realtime.ts` (one connection per tab, started after login, stopped at logout):
- Get ticket through `api/realtime.ts` (uses `api/client.ts`), connect, send `auth`.
- On event → `queryClient.invalidateQueries(...)` per §4 table. Never trust payload data.
- **Reconnect with backoff**: 1 s, 2 s, 4 s, 8 s, 16 s, max 30 s, ±20 % jitter; reset after 60 s
  connected. Close codes `4401`/`4403` → no reconnect; let the normal REST flow handle auth
  (refresh or logout). `4000` → reconnect at once.
- **Polling fallback**: while not connected for > 10 s, the pages that need freshness (orders list,
  dashboard, notifications count) use TanStack Query `refetchInterval: 30_000`; when connected,
  `refetchInterval` is off (notifications keep their existing 60 s poll as a safety net).
- Tab hidden → keep the socket; browser offline → stop retrying until `online`.
- A small connection indicator (dot) in the layout using `components/ui` + tokens only.

## 7. Render / Docker compatibility

- Same origin, same port as the REST API (Spring Boot servlet container, `spring-boot-starter-websocket`).
  No extra port in `Dockerfile` or Render settings.
- Render terminates TLS; the browser uses `wss://` (build the URL from `window.location`:
  `https:` → `wss:`). Vite dev server: add `/ws` to the proxy with `ws: true`.
- `SecurityConfig`: `/ws/events` is `permitAll` at the HTTP level (the ticket is the proof, like
  webhooks) and is added to `PUBLIC_PATHS` explicitly with a comment.
- Render restarts and deploys drop all sockets; the client reconnects with backoff.
- SPA fallback (`SpaWebConfig`) must not catch `/ws/**`.

## 8. Rules

1. `shopId` of a session comes only from the server-side ticket record (from the JWT at ticket time).
2. The client never chooses a destination, shop or topic.
3. Events are sent only after commit and only to the event's shop.
4. Payloads carry ids and types only; data is fetched through REST with full checks.
5. No JWT, ticket or payload in logs; access logs never see the ticket (it is not in the URL).
6. Realtime failure never breaks the write that caused it (async, errors caught).

## 9. Failure handling

| Failure | Behaviour |
|---------|-----------|
| Send to a closed socket | session removed from registry, error ignored |
| Executor queue full (1,000) | event dropped, counter `realtime.dropped`; clients catch up by polling / next event |
| Ticket reused / expired | `4401`; client requests a new ticket once, then backoff |
| Wrong origin | handshake `403` |
| Server restart | all clients reconnect with backoff |
| `REALTIME_ENABLED=false` | ticket endpoint `404`, `/ws/events` not registered; frontend uses polling only |

## 10. Test plan

Unit:
- `RealtimeTicketService`: ticket single use, expires after 30 s (fake ticker), stores shopId from
  `CurrentUser` only.
- `ShopSessionRegistry`: event for shop A reaches only A's sessions; permission filter (a user
  without `STOCK_VIEW` gets no `STOCK_CHANGED`; one without `RETURN_VIEW` gets no `RETURN_CHANGED`).
- Debounce merges repeated events.
- Listener: rolled-back transaction → no send; committed → one send.

Integration (`RealtimeIntegrationTest extends MongoIntegrationTestBase`, `@LocalServerPort` +
`StandardWebSocketClient`):
- Ticket → connect → `auth` → `ready`; create an order through REST → client receives
  `ORDER_CHANGED` with the order id within 2 s.
- Shop B's client receives nothing for shop A's order.
- Reused ticket → `4401`; no `auth` within 5 s → closed; bad `Origin` → handshake rejected.
- JWT in query string is ignored (no auth by URL).
- Staff disabled / role changed → session closed within one sweep (sweep triggered manually in test).
- Shop suspended → `4403`.
- `PLATFORM_ADMIN` ticket request → `403`.

`TenantIsolationTest` → `@Nested class Realtime`: a shop A session never receives any event type
triggered by shop B actions (order, shipment, return, stock, notification).

## 11. Configuration and env variables

```yaml
sellerdesk:
  realtime:
    enabled: ${REALTIME_ENABLED:true}
    allowed-origins: ${REALTIME_ALLOWED_ORIGINS:${APP_URL}}   # comma-separated
    ticket-ttl: PT30S
    auth-timeout: PT5S
    ping-interval: PT25S
    max-session-age: PT15M
```

New env variables (names only): `REALTIME_ENABLED` (optional), `REALTIME_ALLOWED_ORIGINS`
(optional; local `.env` may need `http://localhost:5173` for the Vite dev server).

## 12. Assumptions

1. One backend instance on Render (current `DEPLOYMENT.md`). Multi-instance fan-out is a later task.
2. Plain WebSocket chosen over STOMP (§2); the "in-memory broker" is `ShopSessionRegistry`.
3. Ticket sent as the first message instead of a query parameter, so it never appears in proxy or
   access logs.
4. Events are invalidation signals only; the existing REST endpoints stay the source of truth.
5. Realtime is a convenience: polling keeps the app correct without it.
6. No new permission; event filtering reuses existing view permissions.

Implementation notes (2026-12-04):

7. `ORDER_CHANGED` for create and every status change (user, bulk, courier) comes from one bridge:
   `RealtimeEventListener.onOrderStatusChanged` listens to the existing `OrderStatusChangedEvent`
   (after commit). Edits and return claims publish `RealtimeEvent` directly. Bulk status changes
   send one event per order (each runs in its own transaction); the 500 ms debounce is per id, so
   `id: null` is reserved but not used yet.
8. Debounce is leading + trailing: the first event goes out at once, repeats in the window are
   merged into one push at the end of the window, so the last change is never missed.
9. The listener submits to `realtimeExecutor` by hand instead of `@Async`, so a full queue is caught
   (`realtime.dropped` counter) and can never fail the write (§8 rule 6).
10. Close code `4409 TOO_MANY_SESSIONS` added for §5 limits (no reconnect loop in the client).
    `4403` is used both for `SHOP_SUSPENDED` and for a user without shop (reason text differs).
11. Client messages over 1 KB close the socket with `1009`.
12. `SHIPMENT_CHANGED` carries the shipment id; the frontend invalidates `["shipments"]`, `["orders"]`
    and `["cod"]` (it cannot map a shipment id to its order without a fetch). `ORDER_CHANGED` also
    refreshes `["customers"]` and `["analytics"]`; the dashboard has no live data yet.
13. `TenantIsolationTest$Realtime` drives `RealtimeWebSocketHandler` with in-memory sessions and
    real tickets (MockMvc context); `RealtimeIntegrationTest` uses real sockets on a random port.

## 13. Files and classes to reuse

Backend (existing):
- `common/security/SecurityConfig` (public path), `CurrentUser`, `TenantContext`, `AppUserDetailsService`,
  `JwtService` (not for the socket; tokens stay on REST), `SystemActorScope`.
- `common/config/AsyncConfig` (add `realtimeExecutor`), `CacheConfig` (`realtimeTickets`),
  `AppProperties` (add `Realtime`), `SpaWebConfig` (exclude `/ws/**`).
- Event style: `auth/service/AuthEmailListener` (`@Async` + `@TransactionalEventListener(AFTER_COMMIT)`);
  existing events such as `courier/service/ShipmentReturnedEvent`, `expense/service/ExpenseChangedEvent`.
- Publish points: `OrderService`, `ShipmentService`/`ShipmentEventApplier`, returns service,
  `InventoryService`, `NotificationService`.
- Tests: `MongoIntegrationTestBase`, `TenantIsolationTest`.

Backend (new): `com.sellerdesk.realtime.{controller.RealtimeTicketController,
service.{RealtimeTicketService, ShopSessionRegistry, RealtimeWebSocketHandler, RealtimeEventListener,
RealtimeSessionSweeper, OriginCheckInterceptor}, dto.{TicketResponse}, model.{RealtimeEvent,
RealtimeEventType}}` and `common/config/WebSocketConfig`.

Frontend (new): `api/realtime.ts`, `lib/realtime.ts`, a `useRealtime()` hook in the app layout,
`vite.config.ts` proxy entry for `/ws`.

Docs to update when built: `API.md` (ticket endpoint, socket protocol), `SECURITY.md` (ticket,
origin), `DEPLOYMENT.md` (WebSocket on Render), `ARCHITECTURE.md`.
