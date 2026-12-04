import type { QueryClient, QueryKey } from '@tanstack/react-query'
import { useEffect, useSyncExternalStore } from 'react'
import { refreshAccessToken } from '../api/client'
import { realtimeApi } from '../api/realtime'
import { httpStatusOf } from './apiError'

/**
 * Live updates over one WebSocket per tab (docs/modules/REALTIME.md §6).
 *
 * The socket only says "something changed" (type + id). We never trust its data: each event just
 * invalidates TanStack Query caches, and the normal REST calls refetch with every permission check.
 *
 * Flow: ticket via REST (Bearer header) → open `/ws/events` (no token in the URL) → first message
 * `{"type":"auth","ticket":...}` → server answers `ready`. Reconnect with backoff; while offline for
 * more than 10 s, pages that need fresh data poll every 30 s (`useRealtimePollInterval`).
 */

export type RealtimeStatus = 'idle' | 'connecting' | 'online' | 'offline' | 'disabled'

interface Snapshot {
  status: RealtimeStatus
  /** True when pages should poll because live updates are not working. */
  pollingFallback: boolean
}

type EventType = 'ORDER_CHANGED' | 'SHIPMENT_CHANGED' | 'RETURN_CHANGED' | 'STOCK_CHANGED' | 'NOTIFICATION_CREATED'

/** What each event refreshes (REALTIME.md §4). Prefix keys: everything under them is refetched. */
const INVALIDATES: Record<EventType, QueryKey[]> = {
  ORDER_CHANGED: [['orders'], ['customers'], ['analytics']],
  SHIPMENT_CHANGED: [['shipments'], ['orders'], ['cod']],
  RETURN_CHANGED: [['returns'], ['orders']],
  STOCK_CHANGED: [['inventory'], ['products'], ['orders', 'stock']],
  NOTIFICATION_CREATED: [['notifications']],
}

export const POLL_FALLBACK_MS = 30_000
const FALLBACK_AFTER_MS = 10_000
const BACKOFF_MS = [1_000, 2_000, 4_000, 8_000, 16_000, 30_000]
const STABLE_AFTER_MS = 60_000
const CLIENT_PING_MS = 30_000

// Close codes from the server (backend RealtimeCloseCodes).
const RENEW = 4000
const UNAUTHORIZED = 4401
const FORBIDDEN = 4403
const TOO_MANY = 4409

// ---- tiny external store ---------------------------------------------------------------

let snapshot: Snapshot = { status: 'idle', pollingFallback: false }
const listeners = new Set<() => void>()

function setSnapshot(next: Partial<Snapshot>) {
  const merged = { ...snapshot, ...next }
  if (merged.status === snapshot.status && merged.pollingFallback === snapshot.pollingFallback) return
  snapshot = merged
  listeners.forEach((l) => l())
}

function subscribe(listener: () => void) {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

function getSnapshot() {
  return snapshot
}

// ---- connection --------------------------------------------------------------------------

let queryClient: QueryClient | null = null
let socket: WebSocket | null = null
let running = false
let attempt = 0
let reconnectTimer: ReturnType<typeof setTimeout> | undefined
let fallbackTimer: ReturnType<typeof setTimeout> | undefined
let stableTimer: ReturnType<typeof setTimeout> | undefined
let pingTimer: ReturnType<typeof setInterval> | undefined
let ticketRetried = false

function socketUrl(): string {
  const { protocol, host } = window.location
  return `${protocol === 'https:' ? 'wss:' : 'ws:'}//${host}/ws/events`
}

function clearTimers() {
  clearTimeout(reconnectTimer)
  clearTimeout(stableTimer)
  clearInterval(pingTimer)
  reconnectTimer = stableTimer = pingTimer = undefined
}

/** Starts polling after 10 s without a working socket (not at once: short blips are normal). */
function armFallback() {
  if (fallbackTimer || snapshot.pollingFallback) return
  fallbackTimer = setTimeout(() => {
    fallbackTimer = undefined
    if (snapshot.status !== 'online') setSnapshot({ pollingFallback: true })
  }, FALLBACK_AFTER_MS)
}

function disarmFallback() {
  clearTimeout(fallbackTimer)
  fallbackTimer = undefined
  setSnapshot({ pollingFallback: false })
}

function scheduleReconnect(immediate = false) {
  if (!running) return
  clearTimeout(reconnectTimer)
  if (!navigator.onLine) {
    setSnapshot({ status: 'offline' })
    armFallback()
    return // the 'online' event resumes
  }
  const base = BACKOFF_MS[Math.min(attempt, BACKOFF_MS.length - 1)] ?? 30_000
  const jitter = base * (Math.random() * 0.4 - 0.2)
  const delay = immediate ? 0 : Math.round(base + jitter)
  attempt++
  setSnapshot({ status: immediate ? 'connecting' : 'offline' })
  armFallback()
  reconnectTimer = setTimeout(connect, delay)
}

async function connect() {
  if (!running) return
  setSnapshot({ status: 'connecting' })
  let ticket: string
  try {
    ticket = (await realtimeApi.ticket()).ticket
  } catch (err) {
    const status = httpStatusOf(err)
    if (status === 404) {
      // REALTIME_ENABLED=false on the server: polling only, no retries.
      setSnapshot({ status: 'disabled', pollingFallback: true })
      return
    }
    if (status === 401 || status === 403) {
      // The REST layer already handles refresh / logout; do not loop.
      setSnapshot({ status: 'offline', pollingFallback: true })
      return
    }
    scheduleReconnect()
    return
  }
  if (!running) return

  const ws = new WebSocket(socketUrl())
  socket = ws
  ws.onopen = () => ws.send(JSON.stringify({ type: 'auth', ticket }))
  ws.onmessage = (msg) => onMessage(ws, msg)
  ws.onclose = (e) => onClose(ws, e)
  ws.onerror = () => {
    // onclose follows and decides what to do.
  }
}

function onMessage(ws: WebSocket, msg: MessageEvent) {
  if (ws !== socket || typeof msg.data !== 'string') return
  let data: { type?: string }
  try {
    data = JSON.parse(msg.data) as { type?: string }
  } catch {
    return
  }
  if (data.type === 'ready') {
    ticketRetried = false
    setSnapshot({ status: 'online' })
    disarmFallback()
    // Catch up on anything missed while disconnected.
    if (attempt > 0) invalidateAll()
    clearTimeout(stableTimer)
    stableTimer = setTimeout(() => {
      attempt = 0
    }, STABLE_AFTER_MS)
    clearInterval(pingTimer)
    pingTimer = setInterval(() => {
      if (ws.readyState === WebSocket.OPEN) ws.send('{"type":"ping"}')
    }, CLIENT_PING_MS)
    return
  }
  const keys = INVALIDATES[data.type as EventType]
  if (keys && queryClient) {
    keys.forEach((queryKey) => void queryClient?.invalidateQueries({ queryKey }))
  }
}

function invalidateAll() {
  if (!queryClient) return
  Object.values(INVALIDATES)
    .flat()
    .forEach((queryKey) => void queryClient?.invalidateQueries({ queryKey }))
}

function onClose(ws: WebSocket, e: CloseEvent) {
  if (ws !== socket) return
  socket = null
  clearTimers()
  if (!running) return

  if (e.code === RENEW) {
    attempt = 0
    scheduleReconnect(true)
    return
  }
  if (e.code === UNAUTHORIZED && !ticketRetried) {
    // Maybe the access token was renewed meanwhile, or the ticket expired: one fresh try.
    ticketRetried = true
    void refreshAccessToken().then((token) => (token ? scheduleReconnect(true) : stopWithFallback()))
    return
  }
  if (e.code === UNAUTHORIZED || e.code === FORBIDDEN || e.code === TOO_MANY) {
    // Logged out, permissions changed, shop suspended or too many tabs: no reconnect loop. A REST
    // call lets the normal auth flow react (refresh, or log out with "shop suspended").
    stopWithFallback()
    void queryClient?.invalidateQueries({ queryKey: ['notifications', 'unread-count'] })
    return
  }
  scheduleReconnect()
}

function stopWithFallback() {
  setSnapshot({ status: 'offline', pollingFallback: true })
}

function onOnline() {
  if (running && !socket) {
    attempt = 0
    scheduleReconnect(true)
  }
}

function onOffline() {
  if (running) {
    setSnapshot({ status: 'offline' })
    armFallback()
  }
}

/** Opens the connection (once per tab). Call after login. */
export function startRealtime(client: QueryClient): void {
  queryClient = client
  if (running) return
  running = true
  attempt = 0
  ticketRetried = false
  window.addEventListener('online', onOnline)
  window.addEventListener('offline', onOffline)
  armFallback()
  void connect()
}

/** Closes the connection. Call at logout / when the layout unmounts. */
export function stopRealtime(): void {
  running = false
  clearTimers()
  clearTimeout(fallbackTimer)
  fallbackTimer = undefined
  window.removeEventListener('online', onOnline)
  window.removeEventListener('offline', onOffline)
  const ws = socket
  socket = null
  if (ws && (ws.readyState === WebSocket.OPEN || ws.readyState === WebSocket.CONNECTING)) ws.close(1000)
  setSnapshot({ status: 'idle', pollingFallback: false })
}

// ---- React hooks -------------------------------------------------------------------------

export function useRealtimeStatus(): Snapshot {
  return useSyncExternalStore(subscribe, getSnapshot, getSnapshot)
}

/** Runs the connection while the calling component is mounted and `enabled` is true. */
export function useRealtime(client: QueryClient, enabled: boolean): Snapshot {
  useEffect(() => {
    if (!enabled) return
    startRealtime(client)
    return () => stopRealtime()
  }, [client, enabled])
  return useRealtimeStatus()
}

/**
 * `refetchInterval` for pages that must stay fresh (orders list, notifications count): 30 s while
 * live updates are not working, otherwise `fallback` (default: no polling).
 */
export function useRealtimePollInterval(fallback: number | false = false): number | false {
  const { pollingFallback } = useRealtimeStatus()
  if (!pollingFallback) return fallback
  return fallback === false ? POLL_FALLBACK_MS : Math.min(fallback, POLL_FALLBACK_MS)
}
