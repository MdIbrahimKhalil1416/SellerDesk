import { Link, useSearchParams } from 'react-router'
import { Pagination } from '../../components/ui/Pagination'
import { formatTaka } from '../../lib/money'
import type { ShipmentListParams, ShipmentStatus, ShipmentSummary } from '../../types/shipment'
import { formatDateTime } from '../orders/orderLabels'
import { ShipmentFlags, ShipmentStatusBadge } from './components/ShipmentStatusBadge'
import { useShipmentList } from './queries'
import { COURIER_LABELS, SHIPMENT_STATUS_LABELS, SHIPMENT_STATUSES } from './shipmentLabels'
import { shipmentErrorMessage } from './shipmentErrors'
import { Table, TBody, Td, Th, THead, Tr } from '../../components/ui/Table'
import { EmptyState, ErrorState } from '../../components/ui/EmptyState'
import { ListSkeleton } from '../../components/ui/Skeleton'
import { Tabs } from '../../components/ui/Tabs'
import { PageHeader } from '../../components/ui/PageHeader'
import { TruckIcon } from '../../components/icons'

const PAGE_SIZE = 20

/** What a tab is for, shown above its list. */
const TAB_HINTS: Partial<Record<ShipmentStatus, string>> = {
  BOOKING: 'The courier has not answered yet. SellerDesk retries these automatically.',
  RETURNED: 'Parcels the courier brought back. Each one has a return in Returns: receive it there to choose what goes back on the shelf.',
  FAILED: 'Bookings the courier refused or never answered. Fix the order if needed and send it again.',
}

/**
 * /shipments (ORDER_VIEW). Status tab and page live in the URL (?status=&page=), newest change
 * first. The "Returned" and "Booking failed" tabs are the work queues (docs/modules/COURIER.md §4).
 */
export function ShipmentListPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const statusParam = searchParams.get('status')
  const status = SHIPMENT_STATUSES.find((s) => s === statusParam)
  const params: ShipmentListParams = { status, page: Math.max(0, Number(searchParams.get('page')) || 0), size: PAGE_SIZE }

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

  const list = useShipmentList(params)
  const page = list.data
  const hint = status ? TAB_HINTS[status] : undefined

  return (
    <div className="space-y-5">
      <PageHeader
        title="Shipments"
        description={page ? `${page.totalElements} shipment${page.totalElements === 1 ? '' : 's'}` : undefined}
        className="mb-0"
      />

      <Tabs
        label="Shipment status"
        value={status ?? 'ALL'}
        onChange={(v) => setParams({ status: v === 'ALL' ? null : v })}
        items={[{ value: 'ALL', label: 'All' }, ...SHIPMENT_STATUSES.map((s) => ({ value: s, label: SHIPMENT_STATUS_LABELS[s] }))]}
      />
      {hint && <p className="text-sm text-fg-muted">{hint}</p>}

      {list.isPending ? (
        <ListSkeleton label="Loading shipments" />
      ) : list.isError ? (
        <ErrorState message={shipmentErrorMessage(list.error, 'Could not load shipments.')} onRetry={() => void list.refetch()} retrying={list.isFetching} />
      ) : !page ? null : page.content.length === 0 ? (
        <EmptyState
          icon={<TruckIcon />}
          title={status ? 'No shipments in this tab' : 'No shipments yet'}
          text={status ? `No shipment is “${SHIPMENT_STATUS_LABELS[status]}” right now.` : 'Packed orders you send to a courier appear here.'}
        />
      ) : (
        <div className={list.isFetching ? 'opacity-60 transition-opacity' : undefined} aria-busy={list.isFetching}>
          <ShipmentTable shipments={page.content} />
          <ShipmentCards shipments={page.content} />
          <Pagination page={page.page} totalPages={page.totalPages} loading={list.isFetching} onPage={(p) => setParams({ page: p === 0 ? null : String(p) }, false)} />
        </div>
      )}
    </div>
  )
}


function ShipmentTable({ shipments }: { shipments: ShipmentSummary[] }) {
  return (
    <div className="hidden overflow-x-auto rounded-lg border border-border bg-surface md:block">
      <Table>
        <THead>
          <tr>
            <Th>Order</Th>
            <Th>Courier</Th>
            <Th>Tracking</Th>
            <Th numeric>COD</Th>
            <Th>Status</Th>
            <Th>Updated</Th>
          </tr>
        </THead>
        <TBody>
          {shipments.map((s) => (
            <Tr key={s.id}>
              <Td className="whitespace-nowrap">
                <Link to={`/orders/${s.orderId}`} className="font-medium tabular-nums text-fg hover:text-primary">
                  {s.orderNumber}
                </Link>
              </Td>
              <Td className="text-fg">{COURIER_LABELS[s.provider]}</Td>
              <Td className="font-mono text-fg">{s.trackingCode ?? '—'}</Td>
              <Td numeric className="whitespace-nowrap text-fg">
                {formatTaka(s.codAmount)}
                {s.collectedAmount !== null && s.codMismatch && <span className="block text-xs text-warning">got {formatTaka(s.collectedAmount)}</span>}
              </Td>
              <Td>
                <div className="flex flex-wrap items-center gap-1">
                  <ShipmentStatusBadge status={s.status} />
                  <ShipmentFlags codMismatch={s.codMismatch} needsManualCheck={s.needsManualCheck} />
                </div>
                {s.failureReason && <span className="mt-0.5 block text-xs text-danger">{s.failureReason}</span>}
              </Td>
              <Td className="whitespace-nowrap text-fg-muted">{formatDateTime(s.updatedAt)}</Td>
            </Tr>
          ))}
        </TBody>
      </Table>
    </div>
  )
}

function ShipmentCards({ shipments }: { shipments: ShipmentSummary[] }) {
  return (
    <ul className="space-y-2 md:hidden">
      {shipments.map((s) => (
        <li key={s.id}>
          <Link to={`/orders/${s.orderId}`} className="block rounded-lg border border-border bg-surface p-3">
            <div className="flex items-start justify-between gap-2">
              <p className="font-medium tabular-nums text-fg">{s.orderNumber}</p>
              <ShipmentStatusBadge status={s.status} />
            </div>
            <p className="text-sm text-fg">
              {COURIER_LABELS[s.provider]}
              {s.trackingCode && <span className="font-mono text-xs"> · {s.trackingCode}</span>}
            </p>
            <p className="mt-1 text-sm text-fg-muted">COD {formatTaka(s.codAmount)}</p>
            {s.failureReason && <p className="text-xs text-danger">{s.failureReason}</p>}
            <div className="mt-1 flex items-center justify-between gap-2">
              <ShipmentFlags codMismatch={s.codMismatch} needsManualCheck={s.needsManualCheck} />
              <span className="text-xs text-fg-subtle">{formatDateTime(s.updatedAt)}</span>
            </div>
          </Link>
        </li>
      ))}
    </ul>
  )
}


