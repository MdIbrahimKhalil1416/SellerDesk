import { useNavigate } from 'react-router'
import { cn } from '../../../lib/cn'
import type { AppNotification } from '../../../types/notification'
import { timeAgo } from '../../staff/staffLabels'
import { pathOf } from '../notificationLinks'
import { useMarkRead } from '../queries'

/**
 * One notification row. Clicking it marks it read (for this user only) and opens the related
 * page; "Mark read" marks it without leaving.
 */
export function NotificationItem({ notification: n, compact, onOpen }: {
  notification: AppNotification
  /** Dropdown: smaller, no separate "Mark read" button. */
  compact?: boolean
  /** Called before navigating (closes the dropdown). */
  onOpen?: () => void
}) {
  const navigate = useNavigate()
  const markRead = useMarkRead()
  const path = pathOf(n.link)

  function open() {
    if (!n.read) markRead.mutate(n.id)
    onOpen?.()
    if (path) void navigate(path)
  }

  return (
    <div className={cn('flex gap-3', compact ? 'px-3 py-2.5' : 'px-4 py-3 sm:px-5', !n.read && 'bg-indigo-50/40')}>
      <span
        className={cn('mt-1.5 h-2 w-2 shrink-0 rounded-full', n.read ? 'bg-transparent' : n.severity === 'WARNING' ? 'bg-amber-500' : 'bg-indigo-500')}
        aria-hidden="true"
      />
      <button type="button" onClick={open} className="min-w-0 flex-1 text-left" disabled={!path && n.read}>
        <p className={cn('text-sm text-slate-900', !n.read && 'font-semibold')}>
          {n.title}
          {!n.read && <span className="sr-only"> (unread)</span>}
        </p>
        <p className={cn('text-sm text-slate-600', compact && 'line-clamp-2')}>{n.message}</p>
        <p className="mt-0.5 text-xs text-slate-400">{timeAgo(n.createdAt)}</p>
      </button>
      {!compact && !n.read && (
        <button
          type="button"
          onClick={() => markRead.mutate(n.id)}
          disabled={markRead.isPending}
          className="h-fit shrink-0 rounded-md px-2 py-1 text-xs font-medium text-indigo-600 hover:bg-indigo-50 disabled:opacity-50"
        >
          Mark read
        </button>
      )}
    </div>
  )
}
