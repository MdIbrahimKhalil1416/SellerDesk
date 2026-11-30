import { Link, useSearchParams } from 'react-router'
import { Pagination } from '../../components/ui/Pagination'
import { Select } from '../../components/ui/Select'
import { formatTaka } from '../../lib/money'
import type { ReturnListParams, ReturnStatus, ReturnSummary } from '../../types/return'
import { formatDateTime } from '../orders/orderLabels'
import { ReturnStatusBadge } from './components/ReturnStatusBadge'
import { useReturnList } from './queries'
import { RETURN_KIND_LABELS, RETURN_REASON_LABELS, RETURN_REASON_OPTIONS, RETURN_REASONS, RETURN_STATUS_LABELS, RETURN_STATUSES } from './returnLabels'
import { returnErrorMessage } from './returnErrors'
import { Table, TBody, Td, Th, THead, Tr } from '../../components/ui/Table'
import { EmptyState, ErrorState } from '../../components/ui/EmptyState'
import { ListSkeleton } from '../../components/ui/Skeleton'
import { Tabs } from '../../components/ui/Tabs'
import { PageHeader } from '../../components/ui/PageHeader'
import { ReturnIcon } from '../../components/icons'

const PAGE_SIZE = 20

/** What a tab is for, shown above its list. */
const TAB_HINTS: Partial<Record<ReturnStatus, string>> = {
  EXPECTED: 'Parcels on their way back. Open one when it arrives and record the condition of each item.',
  RECEIVED: 'Checked parcels. Close them once the return shipping cost is known.',
}

/**
 * /returns (RETURN_VIEW). Status tab, reason and page live in the URL (?status=&reason=&page=),
 * newest first. The "Expected" tab is the work queue for whoever opens the parcels.
 */
export function ReturnListPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const status = RETURN_STATUSES.find((s) => s === searchParams.get('status'))
  const reason = RETURN_REASONS.find((r) => r === searchParams.get('reason'))
  const params: ReturnListParams = { status, reason, page: Math.max(0, Number(searchParams.get('page')) || 0), size: PAGE_SIZE }

  function setParams(changes: Record<string, string | null>, resetPage = true) {
    setSearchParams(
      (current) => {
        const next = new URLSearchParams(current)
        for (const [key, value] of Object.entries(changes)) {
          if (value === null || value === '') next.delete(key)
          else next.set(key, value)
        }
        if (resetPage) next.delete('page')
        return next
      },
      { replace: true },
    )
  }

  const list = useReturnList(params)
  const page = list.data
  const hint = status ? TAB_HINTS[status] : undefined
  const filtered = !!status || !!reason

  return (
    <div className="space-y-5">
      <PageHeader
        title="Returns"
        description={page ? `${page.totalElements} return${page.totalElements === 1 ? '' : 's'}` : undefined}
        actions={
          <Select
            label="Reason"
            hideLabel
            value={reason ?? ''}
            onChange={(e) => setParams({ reason: e.target.value })}
            options={[{ value: '', label: 'All reasons' }, ...RETURN_REASON_OPTIONS]}
            className="w-full sm:w-56"
          />
        }
        className="mb-0"
      />

      <Tabs
        label="Return status"
        value={status ?? 'ALL'}
        onChange={(v) => setParams({ status: v === 'ALL' ? null : v })}
        items={[{ value: 'ALL', label: 'All' }, ...RETURN_STATUSES.map((s) => ({ value: s, label: RETURN_STATUS_LABELS[s] }))]}
      />
      {hint && <p className="text-sm text-fg-muted">{hint}</p>}

      {list.isPending ? (
        <ListSkeleton label="Loading returns" />
      ) : list.isError ? (
        <ErrorState message={returnErrorMessage(list.error, 'Could not load returns.')} onRetry={() => void list.refetch()} retrying={list.isFetching} />
      ) : !page ? null : page.content.length === 0 ? (
        <EmptyState
          icon={<ReturnIcon />}
          title={filtered ? 'No returns match' : 'No returns yet'}
          text={
            filtered
              ? `No return is ${[status && `“${RETURN_STATUS_LABELS[status]}”`, reason && `for “${RETURN_REASON_LABELS[reason]}”`].filter(Boolean).join(' ')} right now.`
              : 'Parcels the courier brings back appear here by themselves. Returns after delivery are created from the order page.'
          }
        />
      ) : (
        <div className={list.isFetching ? 'opacity-60 transition-opacity' : undefined} aria-busy={list.isFetching}>
          <ReturnTable returns={page.content} />
          <ReturnCards returns={page.content} />
          <Pagination page={page.page} totalPages={page.totalPages} loading={list.isFetching} onPage={(p) => setParams({ page: p === 0 ? null : String(p) }, false)} />
        </div>
      )}
    </div>
  )
}


function ReturnTable({ returns }: { returns: ReturnSummary[] }) {
  return (
    <div className="hidden overflow-x-auto rounded-lg border border-border bg-surface md:block">
      <Table>
        <THead>
          <tr>
            <Th>Order</Th>
            <Th>Customer</Th>
            <Th>Reason</Th>
            <Th numeric>Units</Th>
            <Th numeric>Loss</Th>
            <Th>Status</Th>
            <Th>Created</Th>
          </tr>
        </THead>
        <TBody>
          {returns.map((r) => (
            <Tr key={r.id}>
              <Td className="whitespace-nowrap">
                <Link to={`/returns/${r.id}`} className="font-medium tabular-nums text-fg hover:text-primary">
                  {r.orderNumber}
                </Link>
                <span className="block text-xs text-fg-muted">{RETURN_KIND_LABELS[r.kind]}</span>
              </Td>
              <Td>
                <span className="block text-fg">{r.customerName}</span>
                <span className="text-xs tabular-nums text-fg-muted">{r.customerPhone}</span>
              </Td>
              <Td className="text-fg">{RETURN_REASON_LABELS[r.reason]}</Td>
              <Td numeric className="text-fg">{r.units}</Td>
              <Td numeric className="whitespace-nowrap text-fg">
                {r.returnShippingLoss === null ? '—' : formatTaka(r.returnShippingLoss)}
              </Td>
              <Td>
                <ReturnStatusBadge status={r.status} />
              </Td>
              <Td className="whitespace-nowrap text-fg-muted">{formatDateTime(r.createdAt)}</Td>
            </Tr>
          ))}
        </TBody>
      </Table>
    </div>
  )
}

function ReturnCards({ returns }: { returns: ReturnSummary[] }) {
  return (
    <ul className="space-y-2 md:hidden">
      {returns.map((r) => (
        <li key={r.id}>
          <Link to={`/returns/${r.id}`} className="block rounded-lg border border-border bg-surface p-3">
            <div className="flex items-start justify-between gap-2">
              <p className="font-medium tabular-nums text-fg">{r.orderNumber}</p>
              <ReturnStatusBadge status={r.status} />
            </div>
            <p className="text-sm text-fg">
              {r.customerName} · {RETURN_REASON_LABELS[r.reason]}
            </p>
            <div className="mt-1 flex items-center justify-between gap-2 text-xs text-fg-muted">
              <span>
                {r.units} unit{r.units === 1 ? '' : 's'} · {RETURN_KIND_LABELS[r.kind]}
              </span>
              <span>{formatDateTime(r.createdAt)}</span>
            </div>
          </Link>
        </li>
      ))}
    </ul>
  )
}


