import { useEffect, useRef, useState } from 'react'
import { Link } from 'react-router'
import { BellIcon } from '../../../components/icons'
import { Spinner } from '../../../components/ui/Spinner'
import { cn } from '../../../lib/cn'
import { errorMessage } from '../../../lib/apiError'
import { useMarkAllRead, useNotificationList, useUnreadCount } from '../queries'
import { NotificationItem } from './NotificationItem'

const LATEST = 8

/**
 * The bell in the top bar: unread badge (polled, see `UNREAD_POLL_MS`) and a dropdown with the
 * latest notifications. The list loads only while the dropdown is open.
 */
export function NotificationBell() {
  const [open, setOpen] = useState(false)
  const unread = useUnreadCount(true)
  const latest = useNotificationList({ page: 0, size: LATEST }, { enabled: open })
  const markAll = useMarkAllRead()
  const ref = useRef<HTMLDivElement>(null)
  const count = unread.data ?? 0

  // Close on a click outside or on Escape.
  useEffect(() => {
    if (!open) return
    function onPointer(e: MouseEvent) {
      if (ref.current && !ref.current.contains(e.target as Node)) setOpen(false)
    }
    function onKey(e: KeyboardEvent) {
      if (e.key === 'Escape') setOpen(false)
    }
    document.addEventListener('mousedown', onPointer)
    document.addEventListener('keydown', onKey)
    return () => {
      document.removeEventListener('mousedown', onPointer)
      document.removeEventListener('keydown', onKey)
    }
  }, [open])

  const items = latest.data?.content ?? []

  return (
    <div className="relative" ref={ref}>
      <button
        type="button"
        onClick={() => setOpen((o) => !o)}
        aria-haspopup="true"
        aria-expanded={open}
        aria-label={count > 0 ? `Notifications, ${count >= 99 ? '99 or more' : count} unread` : 'Notifications'}
        className="relative rounded-lg p-2 text-slate-600 hover:bg-slate-100 hover:text-slate-900"
      >
        <BellIcon />
        {count > 0 && (
          <span className="absolute -right-0.5 -top-0.5 flex h-5 min-w-5 items-center justify-center rounded-full bg-red-600 px-1 text-[11px] font-semibold text-white">
            {count >= 99 ? '99+' : count}
          </span>
        )}
      </button>

      {open && (
        <div className="absolute right-0 z-40 mt-2 w-[min(22rem,calc(100vw-2rem))] overflow-hidden rounded-xl border border-slate-200 bg-white shadow-xl">
          <div className="flex items-center justify-between gap-2 border-b border-slate-200 px-3 py-2.5">
            <p className="text-sm font-semibold text-slate-900">Notifications</p>
            {count > 0 && (
              <button
                type="button"
                onClick={() => markAll.mutate()}
                disabled={markAll.isPending}
                className="rounded-md px-2 py-1 text-xs font-medium text-indigo-600 hover:bg-indigo-50 disabled:opacity-50"
              >
                {markAll.isPending ? 'Marking…' : 'Mark all read'}
              </button>
            )}
          </div>
          <div className="max-h-[60vh] overflow-y-auto">
            {latest.isPending ? (
              <p className="flex items-center gap-2 px-3 py-6 text-sm text-slate-500" role="status">
                <Spinner /> Loading…
              </p>
            ) : latest.isError ? (
              <div className="px-3 py-4 text-sm">
                <p className="text-red-700">{errorMessage(latest.error, 'Could not load notifications.')}</p>
                <button type="button" onClick={() => void latest.refetch()} className="mt-1 font-medium text-indigo-600">
                  Try again
                </button>
              </div>
            ) : items.length === 0 ? (
              <p className="px-3 py-6 text-center text-sm text-slate-500">You are all caught up.</p>
            ) : (
              <ul className={cn('divide-y divide-slate-100', latest.isFetching && 'opacity-70')}>
                {items.map((n) => (
                  <li key={n.id}>
                    <NotificationItem notification={n} compact onOpen={() => setOpen(false)} />
                  </li>
                ))}
              </ul>
            )}
          </div>
          {markAll.isError && <p className="px-3 py-2 text-xs text-red-700">{errorMessage(markAll.error, 'Could not mark them read.')}</p>}
          <Link
            to="/notifications"
            onClick={() => setOpen(false)}
            className="block border-t border-slate-200 px-3 py-2.5 text-center text-sm font-semibold text-indigo-600 hover:bg-slate-50"
          >
            See all notifications
          </Link>
        </div>
      )}
    </div>
  )
}
