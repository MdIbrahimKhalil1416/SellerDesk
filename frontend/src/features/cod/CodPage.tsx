import { useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { TruckIcon } from '../../components/icons'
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
    <div className={cn('space-y-6', selected.size > 0 && 'pb-24')}>
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div>
          <h1 className="text-2xl font-semibold text-slate-900">COD</h1>
          <p className="text-sm text-slate-500">Cash the couriers collected for you, and what they still owe.</p>
        </div>
        <Link to="/cod/settlements" className="text-sm font-semibold text-indigo-600 hover:text-indigo-500">
          Settlements →
        </Link>
      </div>

      <OutstandingCards />

      {missing.isSuccess && missing.data.totalElements > 0 && (
        <Alert tone="info">
          {missing.data.totalElements} finished shipment{missing.data.totalElements === 1 ? '' : 's'} came without the courier’s fees
          and cannot be settled yet. Refresh their status on the order page, or ask the courier for the charges.
        </Alert>
      )}

      <section className="space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h2 className="font-semibold text-slate-900">Unsettled shipments</h2>
          <OutcomeTabs current={outcome} onChange={(o) => setParams({ outcome: o })} />
        </div>

        {list.isPending ? (
          <ListSkeleton />
        ) : list.isError ? (
          <Alert tone="error">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <span>{codErrorMessage(list.error, 'Could not load the shipments.')}</span>
              <Button variant="secondary" onClick={() => void list.refetch()}>
                Try again
              </Button>
            </div>
          </Alert>
        ) : !page ? null : page.content.length === 0 ? (
          <EmptyState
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
        <div className="fixed inset-x-0 bottom-0 z-20 border-t border-slate-200 bg-white/95 px-4 py-3 shadow-lg backdrop-blur lg:left-64">
          <div className="mx-auto flex max-w-5xl flex-wrap items-center justify-between gap-3">
            <p className="text-sm text-slate-700" aria-live="polite">
              <span className="font-medium">{selected.size}</span> selected{provider ? ` · ${COURIER_LABELS[provider]}` : ''} · expected{' '}
              <span className={cn('font-semibold tabular-nums', total <= 0 ? 'text-red-700' : 'text-slate-900')}>{formatTaka(total)}</span>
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
  const tabs: Array<{ value: CodOutcome | null; label: string }> = [{ value: null, label: 'All' }, ...OUTCOMES.map((o) => ({ value: o, label: OUTCOME_LABELS[o] }))]
  return (
    <div className="flex gap-1 rounded-lg bg-slate-100 p-1" role="tablist" aria-label="Outcome">
      {tabs.map((t) => {
        const active = (t.value ?? undefined) === current
        return (
          <button
            key={t.label}
            type="button"
            role="tab"
            aria-selected={active}
            onClick={() => onChange(t.value)}
            className={cn('rounded-md px-3 py-1 text-sm font-medium', active ? 'bg-white text-slate-900 shadow-sm' : 'text-slate-600 hover:text-slate-900')}
          >
            {t.label}
          </button>
        )
      })}
    </div>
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
    <div className="overflow-x-auto rounded-xl border border-slate-200 bg-white">
      <table className="w-full text-left text-sm">
        <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase tracking-wide text-slate-500">
          <tr>
            {selectable && (
              <th className="w-10 px-3 py-3">
                <input
                  type="checkbox"
                  aria-label="Select all on this page"
                  checked={allOnPage}
                  onChange={(e) => onTogglePage(e.target.checked)}
                  className="h-4 w-4 rounded border-slate-300 text-indigo-600 focus:ring-indigo-500"
                />
              </th>
            )}
            <th className="px-3 py-3 font-medium">Order</th>
            <th className="px-3 py-3 font-medium">Outcome</th>
            <th className="hidden px-3 py-3 text-right font-medium sm:table-cell">Collected</th>
            <th className="hidden px-3 py-3 text-right font-medium md:table-cell">Charges</th>
            <th className="px-3 py-3 text-right font-medium">Expected payout</th>
            <th className="hidden px-3 py-3 font-medium lg:table-cell">Finished</th>
          </tr>
        </thead>
        <tbody className="divide-y divide-slate-100">
          {rows.map((s) => {
            const checked = isSelected(s.shipmentId)
            const charges = (s.courierCharge ?? 0) + (s.codFee ?? 0) + (s.outcome === 'RETURNED' ? (s.returnFee ?? 0) : 0)
            return (
              <tr key={s.shipmentId} className={checked ? 'bg-indigo-50/50' : 'hover:bg-slate-50'}>
                {selectable && (
                  <td className="px-3 py-3">
                    <input
                      type="checkbox"
                      aria-label={`Select ${s.orderNumber}`}
                      checked={checked}
                      disabled={!checked && !canSelect(s)}
                      onChange={() => onToggle(s)}
                      className="h-4 w-4 rounded border-slate-300 text-indigo-600 focus:ring-indigo-500 disabled:opacity-40"
                    />
                  </td>
                )}
                <td className="whitespace-nowrap px-3 py-3">
                  <Link to={`/orders/${s.orderId}`} className="font-medium tabular-nums text-slate-900 hover:text-indigo-600">
                    {s.orderNumber}
                  </Link>
                  <span className="block font-mono text-xs text-slate-500">{s.trackingCode ?? '—'}</span>
                </td>
                <td className="px-3 py-3">
                  <span className={s.outcome === 'RETURNED' ? 'text-red-700' : 'text-slate-700'}>{OUTCOME_LABELS[s.outcome]}</span>
                  {s.codMismatch && <span className="block text-xs text-amber-700">COD differs</span>}
                </td>
                <td className="hidden whitespace-nowrap px-3 py-3 text-right tabular-nums text-slate-700 sm:table-cell">
                  {s.outcome === 'DELIVERED' ? formatTaka(s.collectedAmount ?? s.codAmount) : '—'}
                </td>
                <td className="hidden whitespace-nowrap px-3 py-3 text-right tabular-nums text-slate-500 md:table-cell">{formatTaka(charges)}</td>
                <td className={cn('whitespace-nowrap px-3 py-3 text-right font-medium tabular-nums', (s.expectedPayout ?? 0) < 0 ? 'text-red-700' : 'text-slate-900')}>
                  {formatTaka(s.expectedPayout)}
                </td>
                <td className="hidden whitespace-nowrap px-3 py-3 text-slate-500 lg:table-cell">{s.finishedAt ? formatDateTime(s.finishedAt) : '—'}</td>
              </tr>
            )
          })}
        </tbody>
      </table>
    </div>
  )
}

function EmptyState({ title, text }: { title: string; text: string }) {
  return (
    <div className="flex flex-col items-center rounded-xl border border-dashed border-slate-300 bg-white px-6 py-12 text-center">
      <span className="mb-3 rounded-full bg-indigo-50 p-3 text-indigo-600">
        <TruckIcon />
      </span>
      <h3 className="font-semibold text-slate-900">{title}</h3>
      <p className="mt-1 max-w-sm text-sm text-slate-500">{text}</p>
    </div>
  )
}

function ListSkeleton() {
  return (
    <div className="space-y-2" role="status" aria-label="Loading shipments">
      {Array.from({ length: 5 }, (_, i) => (
        <div key={i} className="animate-pulse space-y-2 rounded-xl border border-slate-200 bg-white p-3">
          <div className="h-3 w-1/4 rounded bg-slate-200" />
          <div className="h-3 w-1/3 rounded bg-slate-100" />
        </div>
      ))}
    </div>
  )
}
