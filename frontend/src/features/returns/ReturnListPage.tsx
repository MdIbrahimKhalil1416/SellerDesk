import { Link, useSearchParams } from 'react-router'
import { OrdersIcon } from '../../components/icons'
import { Alert } from '../../components/ui/Alert'
import { Button } from '../../components/ui/Button'
import { Pagination } from '../../components/ui/Pagination'
import { Select } from '../../components/ui/Select'
import { cn } from '../../lib/cn'
import { formatTaka } from '../../lib/money'
import type { ReturnListParams, ReturnStatus, ReturnSummary } from '../../types/return'
import { formatDateTime } from '../orders/orderLabels'
import { ReturnStatusBadge } from './components/ReturnStatusBadge'
import { useReturnList } from './queries'
import { RETURN_KIND_LABELS, RETURN_REASON_LABELS, RETURN_REASON_OPTIONS, RETURN_REASONS, RETURN_STATUS_LABELS, RETURN_STATUSES } from './returnLabels'
import { returnErrorMessage } from './returnErrors'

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
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div>
          <h1 className="text-2xl font-semibold text-slate-900">Returns</h1>
          {page && (
            <p className="text-sm text-slate-500">
              {page.totalElements} return{page.totalElements === 1 ? '' : 's'}
            </p>
          )}
        </div>
        <div className="w-full sm:w-56">
          <Select
            label="Reason"
            value={reason ?? ''}
            onChange={(e) => setParams({ reason: e.target.value })}
            options={[{ value: '', label: 'All reasons' }, ...RETURN_REASON_OPTIONS]}
          />
        </div>
      </div>

      <StatusTabs current={status} onChange={(s) => setParams({ status: s })} />
      {hint && <p className="text-sm text-slate-600">{hint}</p>}

      {list.isPending ? (
        <ListSkeleton />
      ) : list.isError ? (
        <Alert tone="error">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <span>{returnErrorMessage(list.error, 'Could not load returns.')}</span>
            <Button variant="secondary" onClick={() => void list.refetch()}>
              Try again
            </Button>
          </div>
        </Alert>
      ) : !page ? null : page.content.length === 0 ? (
        <EmptyState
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

function StatusTabs({ current, onChange }: { current: ReturnStatus | undefined; onChange: (status: string | null) => void }) {
  const tabs: Array<{ value: ReturnStatus | null; label: string }> = [
    { value: null, label: 'All' },
    ...RETURN_STATUSES.map((s) => ({ value: s, label: RETURN_STATUS_LABELS[s] })),
  ]
  return (
    <div className="-mx-4 overflow-x-auto px-4 sm:mx-0 sm:px-0" role="tablist" aria-label="Return status">
      <div className="flex min-w-max gap-1 border-b border-slate-200">
        {tabs.map((tab) => {
          const active = (tab.value ?? undefined) === current
          return (
            <button
              key={tab.label}
              type="button"
              role="tab"
              aria-selected={active}
              onClick={() => onChange(tab.value)}
              className={cn(
                '-mb-px border-b-2 px-3 py-2 text-sm font-medium transition',
                active ? 'border-indigo-600 text-indigo-700' : 'border-transparent text-slate-500 hover:text-slate-800',
              )}
            >
              {tab.label}
            </button>
          )
        })}
      </div>
    </div>
  )
}

function ReturnTable({ returns }: { returns: ReturnSummary[] }) {
  return (
    <div className="hidden overflow-x-auto rounded-xl border border-slate-200 bg-white md:block">
      <table className="w-full text-left text-sm">
        <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase tracking-wide text-slate-500">
          <tr>
            <th className="px-4 py-3 font-medium">Order</th>
            <th className="px-4 py-3 font-medium">Customer</th>
            <th className="px-4 py-3 font-medium">Reason</th>
            <th className="px-4 py-3 text-right font-medium">Units</th>
            <th className="px-4 py-3 text-right font-medium">Loss</th>
            <th className="px-4 py-3 font-medium">Status</th>
            <th className="px-4 py-3 font-medium">Created</th>
          </tr>
        </thead>
        <tbody className="divide-y divide-slate-100">
          {returns.map((r) => (
            <tr key={r.id} className="hover:bg-slate-50">
              <td className="whitespace-nowrap px-4 py-3">
                <Link to={`/returns/${r.id}`} className="font-medium tabular-nums text-slate-900 hover:text-indigo-600">
                  {r.orderNumber}
                </Link>
                <span className="block text-xs text-slate-500">{RETURN_KIND_LABELS[r.kind]}</span>
              </td>
              <td className="px-4 py-3">
                <span className="block text-slate-900">{r.customerName}</span>
                <span className="text-xs tabular-nums text-slate-500">{r.customerPhone}</span>
              </td>
              <td className="px-4 py-3 text-slate-700">{RETURN_REASON_LABELS[r.reason]}</td>
              <td className="px-4 py-3 text-right tabular-nums text-slate-900">{r.units}</td>
              <td className="whitespace-nowrap px-4 py-3 text-right tabular-nums text-slate-700">
                {r.returnShippingLoss === null ? '—' : formatTaka(r.returnShippingLoss)}
              </td>
              <td className="px-4 py-3">
                <ReturnStatusBadge status={r.status} />
              </td>
              <td className="whitespace-nowrap px-4 py-3 text-slate-500">{formatDateTime(r.createdAt)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

function ReturnCards({ returns }: { returns: ReturnSummary[] }) {
  return (
    <ul className="space-y-2 md:hidden">
      {returns.map((r) => (
        <li key={r.id}>
          <Link to={`/returns/${r.id}`} className="block rounded-xl border border-slate-200 bg-white p-3">
            <div className="flex items-start justify-between gap-2">
              <p className="font-medium tabular-nums text-slate-900">{r.orderNumber}</p>
              <ReturnStatusBadge status={r.status} />
            </div>
            <p className="text-sm text-slate-700">
              {r.customerName} · {RETURN_REASON_LABELS[r.reason]}
            </p>
            <div className="mt-1 flex items-center justify-between gap-2 text-xs text-slate-500">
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

function EmptyState({ title, text }: { title: string; text: string }) {
  return (
    <div className="flex flex-col items-center rounded-xl border border-dashed border-slate-300 bg-white px-6 py-12 text-center">
      <span className="mb-3 rounded-full bg-indigo-50 p-3 text-indigo-600">
        <OrdersIcon />
      </span>
      <h2 className="font-semibold text-slate-900">{title}</h2>
      <p className="mt-1 max-w-sm text-sm text-slate-500">{text}</p>
    </div>
  )
}

function ListSkeleton() {
  return (
    <div className="space-y-2" role="status" aria-label="Loading returns">
      {Array.from({ length: 5 }, (_, i) => (
        <div key={i} className="animate-pulse space-y-2 rounded-xl border border-slate-200 bg-white p-3">
          <div className="h-3 w-1/4 rounded bg-slate-200" />
          <div className="h-3 w-1/3 rounded bg-slate-100" />
        </div>
      ))}
    </div>
  )
}
