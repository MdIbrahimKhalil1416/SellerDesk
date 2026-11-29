import { Link, useSearchParams } from 'react-router'
import { ArrowLeftIcon, OrdersIcon } from '../../components/icons'
import { Alert } from '../../components/ui/Alert'
import { Button } from '../../components/ui/Button'
import { Pagination } from '../../components/ui/Pagination'
import { cn } from '../../lib/cn'
import { formatTaka } from '../../lib/money'
import type { SettlementListParams, SettlementStatus, SettlementSummary } from '../../types/cod'
import { formatDateTime } from '../orders/orderLabels'
import { COURIER_LABELS } from '../shipments/shipmentLabels'
import { formatPeriod, SETTLEMENT_STATUS_LABELS, SETTLEMENT_STATUSES } from './codLabels'
import { codErrorMessage } from './codErrors'
import { DifferenceAmount, SettlementStatusBadge } from './components/SettlementStatusBadge'
import { useSettlementList } from './queries'

const PAGE_SIZE = 20

/** /cod/settlements (COD_VIEW): courier payouts, newest first; status tab and page in the URL. */
export function SettlementListPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const status = SETTLEMENT_STATUSES.find((s) => s === searchParams.get('status'))
  const params: SettlementListParams = { status, page: Math.max(0, Number(searchParams.get('page')) || 0), size: PAGE_SIZE }
  const list = useSettlementList(params)
  const page = list.data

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

  return (
    <div className="space-y-5">
      <Link to="/cod" className="inline-flex items-center gap-1 text-sm font-medium text-slate-600 hover:text-slate-900">
        <ArrowLeftIcon /> COD
      </Link>
      <div>
        <h1 className="text-2xl font-semibold text-slate-900">Settlements</h1>
        {page && (
          <p className="text-sm text-slate-500">
            {page.totalElements} settlement{page.totalElements === 1 ? '' : 's'}
          </p>
        )}
      </div>

      <StatusTabs current={status} onChange={(s) => setParams({ status: s })} />

      {list.isPending ? (
        <ListSkeleton />
      ) : list.isError ? (
        <Alert tone="error">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <span>{codErrorMessage(list.error, 'Could not load settlements.')}</span>
            <Button variant="secondary" onClick={() => void list.refetch()}>
              Try again
            </Button>
          </div>
        </Alert>
      ) : !page ? null : page.content.length === 0 ? (
        <div className="flex flex-col items-center rounded-xl border border-dashed border-slate-300 bg-white px-6 py-12 text-center">
          <span className="mb-3 rounded-full bg-indigo-50 p-3 text-indigo-600">
            <OrdersIcon />
          </span>
          <h2 className="font-semibold text-slate-900">{status ? 'No settlements in this tab' : 'No settlements yet'}</h2>
          <p className="mt-1 max-w-sm text-sm text-slate-500">
            {status
              ? `No settlement is “${SETTLEMENT_STATUS_LABELS[status]}” right now.`
              : 'Select unsettled shipments on the COD page to create one for each courier payout.'}
          </p>
        </div>
      ) : (
        <div className={list.isFetching ? 'opacity-60 transition-opacity' : undefined} aria-busy={list.isFetching}>
          <SettlementTable rows={page.content} />
          <Pagination page={page.page} totalPages={page.totalPages} loading={list.isFetching} onPage={(p) => setParams({ page: p === 0 ? null : String(p) }, false)} />
        </div>
      )}
    </div>
  )
}

function StatusTabs({ current, onChange }: { current: SettlementStatus | undefined; onChange: (status: string | null) => void }) {
  const tabs: Array<{ value: SettlementStatus | null; label: string }> = [
    { value: null, label: 'All' },
    ...SETTLEMENT_STATUSES.map((s) => ({ value: s, label: SETTLEMENT_STATUS_LABELS[s] })),
  ]
  return (
    <div className="-mx-4 overflow-x-auto px-4 sm:mx-0 sm:px-0" role="tablist" aria-label="Settlement status">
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

function SettlementTable({ rows }: { rows: SettlementSummary[] }) {
  return (
    <div className="overflow-x-auto rounded-xl border border-slate-200 bg-white">
      <table className="w-full text-left text-sm">
        <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase tracking-wide text-slate-500">
          <tr>
            <th className="px-4 py-3 font-medium">Settlement</th>
            <th className="hidden px-4 py-3 font-medium md:table-cell">Period</th>
            <th className="px-4 py-3 text-right font-medium">Expected</th>
            <th className="hidden px-4 py-3 text-right font-medium sm:table-cell">Received</th>
            <th className="px-4 py-3 text-right font-medium">Difference</th>
            <th className="px-4 py-3 font-medium">Status</th>
          </tr>
        </thead>
        <tbody className="divide-y divide-slate-100">
          {rows.map((s) => (
            <tr key={s.id} className="hover:bg-slate-50">
              <td className="whitespace-nowrap px-4 py-3">
                <Link to={`/cod/settlements/${s.id}`} className="font-medium tabular-nums text-slate-900 hover:text-indigo-600">
                  {s.number}
                </Link>
                <span className="block text-xs text-slate-500">
                  {COURIER_LABELS[s.provider]} · {s.itemCount} shipment{s.itemCount === 1 ? '' : 's'}
                </span>
              </td>
              <td className="hidden px-4 py-3 text-slate-600 md:table-cell">
                {formatPeriod(s.periodFrom, s.periodTo)}
                <span className="block text-xs text-slate-400">created {formatDateTime(s.createdAt)}</span>
              </td>
              <td className="whitespace-nowrap px-4 py-3 text-right tabular-nums text-slate-900">{formatTaka(s.expectedAmount)}</td>
              <td className="hidden whitespace-nowrap px-4 py-3 text-right tabular-nums text-slate-700 sm:table-cell">{formatTaka(s.receivedAmount)}</td>
              <td className="whitespace-nowrap px-4 py-3 text-right">
                {s.status === 'VOID' ? <span className="text-slate-400">—</span> : <DifferenceAmount difference={s.difference} />}
              </td>
              <td className="px-4 py-3">
                <SettlementStatusBadge status={s.status} />
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

function ListSkeleton() {
  return (
    <div className="space-y-2" role="status" aria-label="Loading settlements">
      {Array.from({ length: 5 }, (_, i) => (
        <div key={i} className="animate-pulse space-y-2 rounded-xl border border-slate-200 bg-white p-3">
          <div className="h-3 w-1/4 rounded bg-slate-200" />
          <div className="h-3 w-1/3 rounded bg-slate-100" />
        </div>
      ))}
    </div>
  )
}
