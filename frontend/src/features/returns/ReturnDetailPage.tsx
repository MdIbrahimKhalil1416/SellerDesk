import { useState, type FormEvent } from 'react'
import { Link, useParams } from 'react-router'
import { ArrowLeftIcon } from '../../components/icons'
import { Alert } from '../../components/ui/Alert'
import { Button } from '../../components/ui/Button'
import { Spinner } from '../../components/ui/Spinner'
import { getApiError } from '../../lib/apiError'
import { formatTaka } from '../../lib/money'
import type { Return, ReturnItem } from '../../types/return'
import { usePermissions } from '../auth/usePermissions'
import { formatDateTime } from '../orders/orderLabels'
import { CountInput } from './components/CountInput'
import { CloseReturnDialog } from './components/ReturnDialogs'
import { ReturnStatusBadge } from './components/ReturnStatusBadge'
import { useCloseReturn, useReceiveReturn, useReturn } from './queries'
import { parseCount, RETURN_KIND_LABELS, RETURN_REASON_LABELS, RETURN_SOURCE_LABELS } from './returnLabels'
import { itemErrorsOf, returnErrorMessage } from './returnErrors'

/** /returns/:id (RETURN_VIEW). */
export function ReturnDetailPage() {
  const { id = '' } = useParams()
  const ret = useReturn(id)

  if (ret.isPending) {
    return (
      <div className="flex items-center gap-3 py-12 text-slate-600" role="status">
        <Spinner /> Loading return…
      </div>
    )
  }
  if (ret.isError) {
    const notFound = getApiError(ret.error)?.code === 'NOT_FOUND'
    return (
      <div className="mx-auto max-w-md rounded-xl border border-slate-200 bg-white p-6 text-center">
        <h1 className="text-lg font-semibold text-slate-900">{notFound ? 'Return not found' : 'Could not load the return'}</h1>
        <p className="mt-2 text-sm text-slate-600">{notFound ? 'The link may be wrong.' : returnErrorMessage(ret.error)}</p>
        <div className="mt-4 flex justify-center gap-2">
          <Link to="/returns" className="text-sm font-semibold text-indigo-600 hover:text-indigo-500">
            Back to returns
          </Link>
          {!notFound && (
            <Button variant="secondary" onClick={() => void ret.refetch()}>
              Try again
            </Button>
          )}
        </div>
      </div>
    )
  }
  return <ReturnDetail key={ret.data.id} ret={ret.data} />
}

function ReturnDetail({ ret }: { ret: Return }) {
  const { can } = usePermissions()
  const close = useCloseReturn(ret.id)
  const [closeOpen, setCloseOpen] = useState(false)
  const [message, setMessage] = useState<string | null>(null)
  // Buttons follow the server's allowedActions (status + RETURN_MANAGE); nothing else is offered.
  const canReceive = ret.allowedActions.includes('RECEIVE')
  const canClose = ret.allowedActions.includes('CLOSE')

  return (
    <div className="mx-auto max-w-5xl space-y-6">
      <Link to="/returns" className="inline-flex items-center gap-1 text-sm font-medium text-slate-600 hover:text-slate-900">
        <ArrowLeftIcon /> Returns
      </Link>

      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <div className="flex flex-wrap items-center gap-2">
            <h1 className="text-2xl font-semibold text-slate-900">
              Return of{' '}
              {can('ORDER_VIEW') ? (
                <Link to={`/orders/${ret.orderId}`} className="tabular-nums hover:text-indigo-600">
                  {ret.orderNumber}
                </Link>
              ) : (
                <span className="tabular-nums">{ret.orderNumber}</span>
              )}
            </h1>
            <ReturnStatusBadge status={ret.status} />
          </div>
          <p className="mt-1 text-sm text-slate-500">
            {formatDateTime(ret.createdAt)} · {RETURN_KIND_LABELS[ret.kind]} · by {ret.createdBy.name}
          </p>
        </div>
        {canClose && (
          <Button
            variant={canReceive ? 'secondary' : 'primary'}
            onClick={() => {
              close.reset()
              setCloseOpen(true)
            }}
          >
            {canReceive ? 'Close without receiving' : 'Close'}
          </Button>
        )}
      </div>

      {message && <Alert tone="success">{message}</Alert>}
      {ret.status === 'EXPECTED' && !canReceive && (
        <Alert tone="info">Waiting for the parcel. Someone with permission to manage returns records its condition when it arrives.</Alert>
      )}

      <div className="grid gap-6 lg:grid-cols-[2fr_1fr]">
        <div className="space-y-6">
          {canReceive ? <ReceiveForm ret={ret} onDone={setMessage} /> : <ItemsTable ret={ret} />}
        </div>
        <InfoSection ret={ret} />
      </div>

      {closeOpen && (
        <CloseReturnDialog
          open
          neverReceived={ret.status === 'EXPECTED'}
          currentLoss={ret.returnShippingLoss}
          busy={close.isPending}
          error={close.isError ? returnErrorMessage(close.error, 'Could not close the return.') : null}
          onConfirm={(body) =>
            close.mutate(body, {
              onSuccess: () => {
                setCloseOpen(false)
                setMessage('Return closed.')
              },
            })
          }
          onClose={() => setCloseOpen(false)}
        />
      )}
    </div>
  )
}

/**
 * "Mark received": per item, how many units go back on the shelf and how many are damaged; the
 * rest is missing (not in the parcel). Starts with everything restockable.
 */
function ReceiveForm({ ret, onDone }: { ret: Return; onDone: (message: string) => void }) {
  const receive = useReceiveReturn(ret.id)
  const [rows, setRows] = useState<Record<string, { restockable: string; damaged: string }>>(() =>
    Object.fromEntries(ret.items.map((i) => [i.variantId, { restockable: String(i.expectedQuantity), damaged: '0' }])),
  )
  const [touched, setTouched] = useState(false)

  const lines = ret.items.map((item) => {
    const row = rows[item.variantId] ?? { restockable: '', damaged: '' }
    const restockable = parseCount(row.restockable, item.expectedQuantity)
    const damaged = parseCount(row.damaged, item.expectedQuantity)
    const tooMany = restockable !== null && damaged !== null && restockable + damaged > item.expectedQuantity
    const missing = restockable !== null && damaged !== null && !tooMany ? item.expectedQuantity - restockable - damaged : null
    return { item, row, restockable, damaged, tooMany, missing }
  })
  const invalid = lines.some((l) => l.restockable === null || l.damaged === null || l.tooMany)
  const serverItemErrors = receive.isError ? itemErrorsOf(receive.error) : new Map<number, string>()
  const toShelf = lines.reduce((sum, l) => sum + (l.restockable ?? 0), 0)

  function set(variantId: string, field: 'restockable' | 'damaged', value: string) {
    setRows((current) => ({ ...current, [variantId]: { ...(current[variantId] ?? { restockable: '', damaged: '' }), [field]: value } }))
  }

  function onSubmit(e: FormEvent) {
    e.preventDefault()
    setTouched(true)
    if (invalid) return
    receive.mutate(
      { items: lines.map((l) => ({ variantId: l.item.variantId, restockable: l.restockable ?? 0, damaged: l.damaged ?? 0 })) },
      { onSuccess: () => onDone(toShelf > 0 ? `Received. ${toShelf} unit${toShelf === 1 ? ' is' : 's are'} back in stock.` : 'Received. Nothing was put back in stock.') },
    )
  }

  return (
    <form onSubmit={onSubmit} noValidate className="rounded-xl border border-slate-200 bg-white">
      <div className="border-b border-slate-200 px-4 py-3 sm:px-5">
        <h2 className="font-semibold text-slate-900">Mark received</h2>
        <p className="text-sm text-slate-500">Open the parcel and record each item. Only units back on the shelf are added to stock.</p>
      </div>
      {receive.isError && (
        <Alert tone="error" className="mx-4 mt-3 sm:mx-5">
          {returnErrorMessage(receive.error, 'Could not save the return.')}
        </Alert>
      )}
      <ul className="divide-y divide-slate-100">
        {lines.map((l, i) => {
          const lineError =
            serverItemErrors.get(i) ??
            (touched && (l.restockable === null || l.damaged === null)
              ? `Enter whole numbers from 0 to ${l.item.expectedQuantity}`
              : touched && l.tooMany
                ? `Together at most ${l.item.expectedQuantity}`
                : undefined)
          return (
            <li key={l.item.variantId} className="flex flex-wrap items-center gap-3 px-4 py-3 sm:px-5">
              <ItemName item={l.item} />
              <label className="flex items-center gap-2 text-sm text-slate-600">
                Back on shelf
                <CountInput
                  label={`${l.item.sku}: units back on the shelf`}
                  value={l.row.restockable}
                  onChange={(e) => set(l.item.variantId, 'restockable', e.target.value)}
                  invalid={!!lineError}
                  disabled={receive.isPending}
                />
              </label>
              <label className="flex items-center gap-2 text-sm text-slate-600">
                Damaged
                <CountInput
                  label={`${l.item.sku}: damaged units`}
                  value={l.row.damaged}
                  onChange={(e) => set(l.item.variantId, 'damaged', e.target.value)}
                  invalid={!!lineError}
                  disabled={receive.isPending}
                />
              </label>
              <p className="w-full text-xs sm:w-auto">
                {lineError ? (
                  <span className="text-red-700">{lineError}</span>
                ) : l.missing ? (
                  <span className="text-amber-700">{l.missing} missing</span>
                ) : null}
              </p>
            </li>
          )
        })}
      </ul>
      <div className="flex justify-end border-t border-slate-200 px-4 py-3 sm:px-5">
        <Button type="submit" loading={receive.isPending}>
          Mark received
        </Button>
      </div>
    </form>
  )
}

function ItemName({ item }: { item: ReturnItem }) {
  return (
    <div className="min-w-0 flex-1 basis-48">
      <p className="truncate font-medium text-slate-900">{item.productName}</p>
      <p className="text-sm text-slate-500">
        {item.variantName} · <span className="font-mono text-xs">{item.sku}</span> · {item.expectedQuantity} expected
      </p>
    </div>
  )
}

/** Read-only items: before receiving (no permission) or after, with the recorded condition. */
function ItemsTable({ ret }: { ret: Return }) {
  const received = ret.status !== 'EXPECTED' && ret.items.some((i) => i.restockableQuantity !== null)
  return (
    <section className="rounded-xl border border-slate-200 bg-white">
      <h2 className="border-b border-slate-200 px-4 py-3 font-semibold text-slate-900 sm:px-5">Items</h2>
      <ul className="divide-y divide-slate-100">
        {ret.items.map((item) => (
          <li key={item.variantId} className="flex flex-wrap items-center gap-3 px-4 py-3 text-sm sm:px-5">
            <ItemName item={item} />
            {received ? (
              <span className="flex flex-wrap gap-1">
                <Chip tone="green" text={`${item.restockableQuantity ?? 0} back on shelf`} />
                {!!item.damagedQuantity && <Chip tone="red" text={`${item.damagedQuantity} damaged`} />}
                {!!item.missingQuantity && <Chip tone="amber" text={`${item.missingQuantity} missing`} />}
              </span>
            ) : (
              <span className="text-slate-500">{ret.status === 'CLOSED' ? 'Never received' : 'Not received yet'}</span>
            )}
          </li>
        ))}
      </ul>
    </section>
  )
}

function Chip({ tone, text }: { tone: 'green' | 'red' | 'amber'; text: string }) {
  const styles = {
    green: 'bg-emerald-50 text-emerald-800 ring-emerald-200',
    red: 'bg-red-50 text-red-800 ring-red-200',
    amber: 'bg-amber-50 text-amber-800 ring-amber-200',
  }[tone]
  return <span className={`rounded-full px-2 py-0.5 text-xs font-medium ring-1 ${styles}`}>{text}</span>
}

function InfoSection({ ret }: { ret: Return }) {
  return (
    <section className="h-fit rounded-xl border border-slate-200 bg-white p-4 text-sm sm:p-5">
      <h2 className="font-semibold text-slate-900">Details</h2>
      <dl className="mt-2 grid grid-cols-[auto_1fr] gap-x-4 gap-y-1">
        <dt className="text-slate-500">Customer</dt>
        <dd className="text-slate-900">
          {ret.customer.name}
          <span className="block tabular-nums text-slate-500">{ret.customer.phone}</span>
        </dd>
        <dt className="text-slate-500">Reason</dt>
        <dd className="text-slate-900">{RETURN_REASON_LABELS[ret.reason]}</dd>
        <dt className="text-slate-500">Created by</dt>
        <dd className="text-slate-700">{RETURN_SOURCE_LABELS[ret.source]}</dd>
        <dt className="text-slate-500">Shipping loss</dt>
        <dd className="tabular-nums text-slate-900">{ret.returnShippingLoss === null ? 'Not entered' : formatTaka(ret.returnShippingLoss)}</dd>
        {ret.damagedValue > 0 && (
          <>
            <dt className="text-slate-500">Damaged value</dt>
            <dd className="tabular-nums text-red-700">{formatTaka(ret.damagedValue)}</dd>
          </>
        )}
        {ret.receivedAt && (
          <>
            <dt className="text-slate-500">Received</dt>
            <dd className="text-slate-700">
              {formatDateTime(ret.receivedAt)}
              {ret.receivedBy && ` · ${ret.receivedBy.name}`}
            </dd>
          </>
        )}
        {ret.closedAt && (
          <>
            <dt className="text-slate-500">Closed</dt>
            <dd className="text-slate-700">
              {formatDateTime(ret.closedAt)}
              {ret.closedBy && ` · ${ret.closedBy.name}`}
            </dd>
          </>
        )}
      </dl>
      {ret.notes && <p className="mt-3 whitespace-pre-line text-slate-700">{ret.notes}</p>}
    </section>
  )
}
