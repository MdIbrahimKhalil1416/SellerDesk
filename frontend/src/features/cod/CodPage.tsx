import { useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { Alert } from '../../components/ui/Alert'
import { Button } from '../../components/ui/Button'
import { Pagination } from '../../components/ui/Pagination'
import { cn } from '../../lib/cn'
import { formatTaka } from '../../lib/money'
import type { CodOutcome, CodShipment, CodShipmentListParams } from '../../types/cod'
import type { CourierCode } from '../../types/shipment'
import { usePermissions } from '../auth/usePermissions'
import { formatDateTime } from '../orders/orderLabels'
import { COURIER_LABELS } from '../shipments/shipmentLabels'
import { MAX_SETTLEMENT_ITEMS, OUTCOME_LABELS } from './codLabels'
import { codErrorMessage, shipmentErrorsOf } from './codErrors'
import { CreateSettlementDialog } from './components/CodDialogs'
import { OutstandingCards } from './components/OutstandingCards'
import { useCreateSettlement, useMissingFees, useUnsettledShipments } from './queries'
import { Table, TBody, Td, Th, THead, Tr } from '../../components/ui/Table'
import { EmptyState, ErrorState } from '../../components/ui/EmptyState'
import { PageHeader } from '../../components/ui/PageHeader'
import { ListSkeleton } from '../../components/ui/Skeleton'
import { Checkbox } from '../../components/ui/Checkbox'
import { Segmented } from '../../components/ui/Tabs'
import { ArrowRightIcon, CashIcon } from '../../components/icons'

const PAGE_SIZE = 50
const OUTCOMES: CodOutcome[] = ['DELIVERED', 'RETURNED']

/** A chosen shipment: what the selection total and the create request need. */
interface Picked {
  provider: CourierCode
  expectedPayout: number
}

/**
 * /cod (COD_VIEW): what couriers still owe, and the finished shipments that are in no settlement
 * yet. With COD_MANAGE the user ticks shipments (also across pages) and sees the expected payout of
 * the selection add up live; "Create settlement" turns it into one courier payout. All amounts come
 * from the server in poisha; the total here is only a sum of those integers.
 */
export function CodPage() {
  const { can } = usePermissions()
  const canManage = can('COD_MANAGE')
  const navigate = useNavigate()
  const [searchParams, setSearchParams] = useSearchParams()
  const outcome = OUTCOMES.find((o) => o === searchParams.get('outcome'))
  const params: CodShipmentListParams = { outcome, page: Math.max(0, Number(searchParams.get('page')) || 0), size: PAGE_SIZE }

  const list = useUnsettledShipments(params)
  const missing = useMissingFees(0)
  const create = useCreateSettlement()
  const [selected, setSelected] = useState<Map<string, Picked>>(new Map())
  const [dialogOpen, setDialogOpen] = useState(false)
  // One requestId per opened dialog: a double click creates one settlement.
  const [requestId, setRequestId] = useState(() => crypto.randomUUID())

  const page = list.data
  const total = [...selected.values()].reduce((sum, p) => sum + p.expectedPayout, 0)
  const provider = selected.size > 0 ? [...selected.values()][0]?.provider : undefined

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

  /** Only shipments of one courier go into a settlement, at most 500. */
  function selectable(s: CodShipment): boolean {
    return s.expectedPayout !== null && (!provider || s.provider === provider) && (selected.has(s.shipmentId) || selected.size < MAX_SETTLEMENT_ITEMS)
  }

  function toggle(s: CodShipment) {
    setSelected((current) => {
      const next = new Map(current)
      if (next.has(s.shipmentId)) next.delete(s.shipmentId)
      else if (s.expectedPayout !== null) next.set(s.shipmentId, { provider: s.provider, expectedPayout: s.expectedPayout })
      return next
    })
  }

  function togglePage(rows: CodShipment[], on: boolean) {
    setSelected((current) => {
      const next = new Map(current)
      for (const s of rows) {
        if (!on) next.delete(s.shipmentId)
        else if (s.expectedPayout !== null && next.size < MAX_SETTLEMENT_ITEMS
          && (next.size === 0 || [...next.values()][0]?.provider === s.provider)) {
          next.set(s.shipmentId, { provider: s.provider, expectedPayout: s.expectedPayout })
        }
      }
      return next
    })
  }

  function openDialog() {
    create.reset()
    setRequestId(crypto.randomUUID())
    setDialogOpen(true)
  }

  function onCreate(body: { providerReference?: string; notes?: string }) {
    if (!provider) return
    create.mutate(
      { requestId, provider, shipmentIds: [...selected.keys()], ...body },
      {
        onSuccess: (s) => {
          setDialogOpen(false)
          setSelected(new Map())
          void navigate(`/cod/settlements/${s.id}`)
        },
      },
    )
  }

  return (
    <div className="space-y-5">
      <PageHeader
        title="COD"
        description={<>Cash the couriers collected for you, and what they still owe.</>}
        actions={
          <>
            <Link to="/cod/settlements" className="inline-flex h-9 items-center gap-1 rounded-md px-3 text-sm font-medium text-primary hover:bg-primary-soft">
              Settlements <ArrowRightIcon size={14} />
            </Link>
          </>
        }
        className="mb-0"
      />

      <OutstandingCards />

      {missing.isSuccess && missing.data.totalElements > 0 && (
        <Alert tone="info">
          {missing.data.totalElements} finished shipment{missing.data.totalElements === 1 ? '' : 's'} came without the courier’s fees
          and cannot be settled yet. Refresh their status on the order page, or ask the courier for the charges.
        </Alert>
      )}

      <section className="space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h2 className="font-semibold text-fg">Unsettled shipments</h2>
          <OutcomeTabs current={outcome} onChange={(o) => setParams({ outcome: o })} />
        </div>

        {list.isPending ? (
          <ListSkeleton label="Loading shipments" />
        ) : list.isError ? (
          <ErrorState message={codErrorMessage(list.error, 'Could not load the shipments.')} onRetry={() => void list.refetch()} retrying={list.isFetching} />
        ) : !page ? null : page.content.length === 0 ? (
          <EmptyState
            icon={<CashIcon />}
            title={outcome ? `No unsettled ${OUTCOME_LABELS[outcome].toLowerCase()} shipments` : 'Everything is settled'}
            text="Delivered and returned courier parcels appear here until they are part of a settlement."
          />
        ) : (
          <div className={list.isFetching ? 'opacity-60 transition-opacity' : undefined} aria-busy={list.isFetching}>
            <ShipmentTable
              rows={page.content}
              selectable={canManage}
              isSelected={(id) => selected.has(id)}
              canSelect={selectable}
              onToggle={toggle}
              onTogglePage={(on) => togglePage(page.content, on)}
            />
            <Pagination page={page.page} totalPages={page.totalPages} loading={list.isFetching} onPage={(p) => setParams({ page: p === 0 ? null : String(p) }, false)} />
          </div>
        )}
      </section>

      {canManage && selected.size > 0 && (
        <div className="sticky bottom-0 z-10 -mx-4 border-t border-border bg-surface px-4 py-3 shadow-overlay sm:mx-0 sm:rounded-lg sm:border">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <p className="text-sm text-fg" aria-live="polite">
              <span className="font-medium">{selected.size}</span> selected{provider ? ` · ${COURIER_LABELS[provider]}` : ''} · expected{' '}
              <span className={cn('font-semibold tabular-nums', total <= 0 ? 'text-danger' : 'text-fg')}>{formatTaka(total)}</span>
            </p>
            <div className="flex gap-2">
              <Button variant="secondary" onClick={() => setSelected(new Map())}>
                Clear
              </Button>
              <Button onClick={openDialog} disabled={total <= 0} title={total <= 0 ? 'Add delivered shipments: the total must be positive' : undefined}>
                Create settlement
              </Button>
            </div>
          </div>
        </div>
      )}

      {dialogOpen && (
        <CreateSettlementDialog
          open
          count={selected.size}
          expected={total}
          busy={create.isPending}
          error={create.isError ? codErrorMessage(create.error, 'Could not create the settlement.') : null}
          errorDetails={shipmentErrorsOf(create.error)}
          onConfirm={onCreate}
          onClose={() => setDialogOpen(false)}
        />
      )}
    </div>
  )
}

function OutcomeTabs({ current, onChange }: { current: CodOutcome | undefined; onChange: (o: string | null) => void }) {
  return (
    <Segmented
      label="Outcome"
      size="sm"
      value={current ?? 'ALL'}
      onChange={(v) => onChange(v === 'ALL' ? null : v)}
      items={[{ value: 'ALL', label: 'All' }, ...OUTCOMES.map((o) => ({ value: o, label: OUTCOME_LABELS[o] }))]}
    />
  )
}

function ShipmentTable({ rows, selectable, isSelected, canSelect, onToggle, onTogglePage }: {
  rows: CodShipment[]
  selectable: boolean
  isSelected: (id: string) => boolean
  canSelect: (s: CodShipment) => boolean
  onToggle: (s: CodShipment) => void
  onTogglePage: (on: boolean) => void
}) {
  const allOnPage = rows.length > 0 && rows.every((r) => isSelected(r.shipmentId))
  return (
    <div className="overflow-x-auto rounded-lg border border-border bg-surface">
      <Table>
        <THead>
          <tr>
            {selectable && (
              <Th className="w-10">
                <Checkbox label="Select all on this page" hideLabel checked={allOnPage} onChange={(e) => onTogglePage(e.target.checked)} />
              </Th>
            )}
            <Th>Order</Th>
            <Th>Outcome</Th>
            <Th numeric className="hidden sm:table-cell">Collected</Th>
            <Th numeric className="hidden md:table-cell">Charges</Th>
            <Th numeric>Expected payout</Th>
            <Th className="hidden lg:table-cell">Finished</Th>
          </tr>
        </THead>
        <TBody>
          {rows.map((s) => {
            const checked = isSelected(s.shipmentId)
            const charges = (s.courierCharge ?? 0) + (s.codFee ?? 0) + (s.outcome === 'RETURNED' ? (s.returnFee ?? 0) : 0)
            return (
              <Tr key={s.shipmentId} selected={checked}>
                {selectable && (
                  <Td>
                    <Checkbox
                      label={`Select ${s.orderNumber}`}
                      hideLabel
                      checked={checked}
                      disabled={!checked && !canSelect(s)}
                      onChange={() => onToggle(s)}
                    />
                  </Td>
                )}
                <Td className="whitespace-nowrap">
                  <Link to={`/orders/${s.orderId}`} className="font-medium tabular-nums text-fg hover:text-primary">
                    {s.orderNumber}
                  </Link>
                  <span className="block font-mono text-xs text-fg-muted">{s.trackingCode ?? '—'}</span>
                </Td>
                <Td>
                  <span className={s.outcome === 'RETURNED' ? 'text-danger' : 'text-fg'}>{OUTCOME_LABELS[s.outcome]}</span>
                  {s.codMismatch && <span className="block text-xs text-warning">COD differs</span>}
                </Td>
                <Td numeric className="hidden whitespace-nowrap text-fg sm:table-cell">
                  {s.outcome === 'DELIVERED' ? formatTaka(s.collectedAmount ?? s.codAmount) : '—'}
                </Td>
                <Td numeric className="hidden whitespace-nowrap text-fg-muted md:table-cell">{formatTaka(charges)}</Td>
                <Td numeric className={cn('whitespace-nowrap', (s.expectedPayout ?? 0) < 0 ? 'text-danger' : 'text-fg')}>
                  {formatTaka(s.expectedPayout)}
                </Td>
                <Td className="hidden whitespace-nowrap text-fg-muted lg:table-cell">{s.finishedAt ? formatDateTime(s.finishedAt) : '—'}</Td>
              </Tr>
            )
          })}
        </TBody>
      </Table>
    </div>
  )
}


