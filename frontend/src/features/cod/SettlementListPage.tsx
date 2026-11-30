import { Link, useSearchParams } from 'react-router'
import { OrdersIcon } from '../../components/icons'
import { Pagination } from '../../components/ui/Pagination'
import { formatTaka } from '../../lib/money'
import type { SettlementListParams, SettlementSummary } from '../../types/cod'
import { formatDateTime } from '../orders/orderLabels'
import { COURIER_LABELS } from '../shipments/shipmentLabels'
import { formatPeriod, SETTLEMENT_STATUS_LABELS, SETTLEMENT_STATUSES } from './codLabels'
import { codErrorMessage } from './codErrors'
import { DifferenceAmount, SettlementStatusBadge } from './components/SettlementStatusBadge'
import { useSettlementList } from './queries'
import { Table, TBody, Td, Th, THead, Tr } from '../../components/ui/Table'
import { ErrorState } from '../../components/ui/EmptyState'
import { ListSkeleton } from '../../components/ui/Skeleton'
import { Tabs } from '../../components/ui/Tabs'
import { PageHeader } from '../../components/ui/PageHeader'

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
      <PageHeader
        back={{ to: '/cod', label: 'COD' }}
        title="Settlements"
        description={page ? `${page.totalElements} settlement${page.totalElements === 1 ? '' : 's'}` : undefined}
        className="mb-0"
      />

      <Tabs
        label="Settlement status"
        value={status ?? 'ALL'}
        onChange={(v) => setParams({ status: v === 'ALL' ? null : v })}
        items={[{ value: 'ALL', label: 'All' }, ...SETTLEMENT_STATUSES.map((s) => ({ value: s, label: SETTLEMENT_STATUS_LABELS[s] }))]}
      />

      {list.isPending ? (
        <ListSkeleton label="Loading settlements" />
      ) : list.isError ? (
        <ErrorState message={codErrorMessage(list.error, 'Could not load settlements.')} onRetry={() => void list.refetch()} retrying={list.isFetching} />
      ) : !page ? null : page.content.length === 0 ? (
        <div className="flex flex-col items-center rounded-lg border border-dashed border-border-strong bg-surface px-6 py-12 text-center">
          <span className="mb-3 rounded-full bg-primary-soft p-3 text-primary">
            <OrdersIcon />
          </span>
          <h2 className="font-semibold text-fg">{status ? 'No settlements in this tab' : 'No settlements yet'}</h2>
          <p className="mt-1 max-w-sm text-sm text-fg-muted">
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


function SettlementTable({ rows }: { rows: SettlementSummary[] }) {
  return (
    <div className="overflow-x-auto rounded-lg border border-border bg-surface">
      <Table>
        <THead>
          <tr>
            <Th>Settlement</Th>
            <Th className="hidden md:table-cell">Period</Th>
            <Th numeric>Expected</Th>
            <Th numeric className="hidden sm:table-cell">Received</Th>
            <Th numeric>Difference</Th>
            <Th>Status</Th>
          </tr>
        </THead>
        <TBody>
          {rows.map((s) => (
            <Tr key={s.id}>
              <Td className="whitespace-nowrap">
                <Link to={`/cod/settlements/${s.id}`} className="font-medium tabular-nums text-fg hover:text-primary">
                  {s.number}
                </Link>
                <span className="block text-xs text-fg-muted">
                  {COURIER_LABELS[s.provider]} · {s.itemCount} shipment{s.itemCount === 1 ? '' : 's'}
                </span>
              </Td>
              <Td className="hidden text-fg-muted md:table-cell">
                {formatPeriod(s.periodFrom, s.periodTo)}
                <span className="block text-xs text-fg-subtle">created {formatDateTime(s.createdAt)}</span>
              </Td>
              <Td numeric className="whitespace-nowrap text-fg">{formatTaka(s.expectedAmount)}</Td>
              <Td numeric className="hidden whitespace-nowrap text-fg sm:table-cell">{formatTaka(s.receivedAmount)}</Td>
              <Td numeric className="whitespace-nowrap">
                {s.status === 'VOID' ? <span className="text-fg-subtle">—</span> : <DifferenceAmount difference={s.difference} />}
              </Td>
              <Td>
                <SettlementStatusBadge status={s.status} />
              </Td>
            </Tr>
          ))}
        </TBody>
      </Table>
    </div>
  )
}

