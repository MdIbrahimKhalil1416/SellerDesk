import { useSearchParams } from 'react-router'
import { BellIcon } from '../../components/icons'
import { Alert } from '../../components/ui/Alert'
import { Button } from '../../components/ui/Button'
import { Pagination } from '../../components/ui/Pagination'
import { errorMessage } from '../../lib/apiError'
import { NotificationItem } from './components/NotificationItem'
import { useMarkAllRead, useNotificationList, useUnreadCount } from './queries'
import { ErrorState } from '../../components/ui/EmptyState'
import { PageHeader } from '../../components/ui/PageHeader'
import { Segmented } from '../../components/ui/Tabs'
import { ListSkeleton } from '../../components/ui/Skeleton'
import { EmptyState } from '../../components/ui/EmptyState'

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
      <PageHeader
        title="Notifications"
        description={<>Kept for 90 days.</>}
        actions={
          <>
            {(unread.data ?? 0) > 0 && (
              <Button variant="secondary" loading={markAll.isPending} onClick={() => markAll.mutate()}>
                Mark all read
              </Button>
            )}
          </>
        }
        className="mb-0"
      />

      <Segmented
        label="Filter"
        value={unreadOnly ? 'unread' : 'all'}
        onChange={(v) => setParams({ unread: v === 'unread' ? '1' : null })}
        items={[
          { value: 'all', label: 'All' },
          { value: 'unread', label: `Unread${unread.data ? ` (${unread.data >= 99 ? '99+' : unread.data})` : ''}` },
        ]}
      />

      {markAll.isError && <Alert tone="error">{errorMessage(markAll.error, 'Could not mark them read.')}</Alert>}

      {list.isPending ? (
        <ListSkeleton label="Loading notifications" rows={5} />
      ) : list.isError ? (
        <ErrorState message={errorMessage(list.error, 'Could not load notifications.')} onRetry={() => void list.refetch()} retrying={list.isFetching} />
      ) : !data ? null : data.content.length === 0 ? (
        <EmptyState
          icon={<BellIcon />}
          title={unreadOnly ? 'No unread notifications' : 'No notifications yet'}
          text={
            unreadOnly
              ? 'You are all caught up.'
              : 'Low stock, orders waiting too long, received returns and courier payout differences show up here.'
          }
        />
      ) : (
        <div className={list.isFetching ? 'opacity-60 transition-opacity' : undefined} aria-busy={list.isFetching}>
          <ul className="divide-y divide-border overflow-hidden rounded-lg border border-border bg-surface">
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
