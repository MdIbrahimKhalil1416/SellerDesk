import { useSearchParams } from 'react-router'
import { BellIcon } from '../../components/icons'
import { Alert } from '../../components/ui/Alert'
import { Button } from '../../components/ui/Button'
import { Pagination } from '../../components/ui/Pagination'
import { errorMessage } from '../../lib/apiError'
import { cn } from '../../lib/cn'
import { NotificationItem } from './components/NotificationItem'
import { useMarkAllRead, useNotificationList, useUnreadCount } from './queries'

const PAGE_SIZE = 20

/**
 * /notifications (any shop user): all notifications this user may see, newest first. "Unread"
 * filter and page live in the URL (?unread=1&page=). Read state is per user.
 */
export function NotificationsPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const unreadOnly = searchParams.get('unread') === '1'
  const page = Math.max(0, Number(searchParams.get('page')) || 0)
  const list = useNotificationList({ unread: unreadOnly, page, size: PAGE_SIZE })
  const unread = useUnreadCount(true)
  const markAll = useMarkAllRead()
  const data = list.data

  function setParams(changes: Record<string, string | null>, resetPage = true) {
    setSearchParams(
      (current) => {
        const next = new URLSearchParams(current)
        for (const [key, value] of Object.entries(changes)) {
          if (value === null) next.delete(key)
          else next.set(key, value)
        }
        if (resetPage) next.delete('page')
        return next
      },
      { replace: true },
    )
  }

  return (
    <div className="mx-auto max-w-3xl space-y-5">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div>
          <h1 className="text-2xl font-semibold text-slate-900">Notifications</h1>
          <p className="text-sm text-slate-500">Kept for 90 days.</p>
        </div>
        {(unread.data ?? 0) > 0 && (
          <Button variant="secondary" loading={markAll.isPending} onClick={() => markAll.mutate()}>
            Mark all read
          </Button>
        )}
      </div>

      <div className="flex gap-1 rounded-lg bg-slate-100 p-1 sm:w-fit" role="tablist" aria-label="Filter">
        {[
          { value: false, label: 'All' },
          { value: true, label: `Unread${unread.data ? ` (${unread.data >= 99 ? '99+' : unread.data})` : ''}` },
        ].map((tab) => (
          <button
            key={String(tab.value)}
            type="button"
            role="tab"
            aria-selected={unreadOnly === tab.value}
            onClick={() => setParams({ unread: tab.value ? '1' : null })}
            className={cn(
              'flex-1 rounded-md px-3 py-1.5 text-sm font-medium sm:flex-none',
              unreadOnly === tab.value ? 'bg-white text-slate-900 shadow-sm' : 'text-slate-600 hover:text-slate-900',
            )}
          >
            {tab.label}
          </button>
        ))}
      </div>

      {markAll.isError && <Alert tone="error">{errorMessage(markAll.error, 'Could not mark them read.')}</Alert>}

      {list.isPending ? (
        <div className="space-y-2" role="status" aria-label="Loading notifications">
          {Array.from({ length: 5 }, (_, i) => (
            <div key={i} className="animate-pulse space-y-2 rounded-xl border border-slate-200 bg-white p-4">
              <div className="h-3 w-1/3 rounded bg-slate-200" />
              <div className="h-3 w-2/3 rounded bg-slate-100" />
            </div>
          ))}
        </div>
      ) : list.isError ? (
        <Alert tone="error">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <span>{errorMessage(list.error, 'Could not load notifications.')}</span>
            <Button variant="secondary" onClick={() => void list.refetch()}>
              Try again
            </Button>
          </div>
        </Alert>
      ) : !data ? null : data.content.length === 0 ? (
        <div className="flex flex-col items-center rounded-xl border border-dashed border-slate-300 bg-white px-6 py-12 text-center">
          <span className="mb-3 rounded-full bg-indigo-50 p-3 text-indigo-600">
            <BellIcon />
          </span>
          <h2 className="font-semibold text-slate-900">{unreadOnly ? 'No unread notifications' : 'No notifications yet'}</h2>
          <p className="mt-1 max-w-sm text-sm text-slate-500">
            {unreadOnly
              ? 'You are all caught up.'
              : 'Low stock, orders waiting too long, received returns and courier payout differences show up here.'}
          </p>
        </div>
      ) : (
        <div className={list.isFetching ? 'opacity-60 transition-opacity' : undefined} aria-busy={list.isFetching}>
          <ul className="divide-y divide-slate-100 overflow-hidden rounded-xl border border-slate-200 bg-white">
            {data.content.map((n) => (
              <li key={n.id}>
                <NotificationItem notification={n} />
              </li>
            ))}
          </ul>
          <Pagination page={data.page} totalPages={data.totalPages} loading={list.isFetching} onPage={(p) => setParams({ page: p === 0 ? null : String(p) }, false)} />
        </div>
      )}
    </div>
  )
}
