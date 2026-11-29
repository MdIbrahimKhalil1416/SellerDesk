import { useState } from 'react'
import { Link, useParams } from 'react-router'
import { ArrowLeftIcon } from '../../components/icons'
import { Alert } from '../../components/ui/Alert'
import { Button } from '../../components/ui/Button'
import { Spinner } from '../../components/ui/Spinner'
import { getApiError } from '../../lib/apiError'
import { cn } from '../../lib/cn'
import { formatTaka } from '../../lib/money'
import type { Settlement } from '../../types/cod'
import { formatDateTime } from '../orders/orderLabels'
import { COURIER_LABELS } from '../shipments/shipmentLabels'
import { differenceTone, formatPeriod, OUTCOME_LABELS, PAYMENT_METHOD_LABELS } from './codLabels'
import { codErrorMessage } from './codErrors'
import { ReasonDialog, RecordPaymentDialog } from './components/CodDialogs'
import { DifferenceAmount, SettlementStatusBadge } from './components/SettlementStatusBadge'
import { useRecordPayment, useSettlement, useSettlementAction } from './queries'

/** /cod/settlements/:id (COD_VIEW). */
export function SettlementDetailPage() {
  const { id = '' } = useParams()
  const settlement = useSettlement(id)

  if (settlement.isPending) {
    return (
      <div className="flex items-center gap-3 py-12 text-slate-600" role="status">
        <Spinner /> Loading settlement…
      </div>
    )
  }
  if (settlement.isError) {
    const notFound = getApiError(settlement.error)?.code === 'NOT_FOUND'
    return (
      <div className="mx-auto max-w-md rounded-xl border border-slate-200 bg-white p-6 text-center">
        <h1 className="text-lg font-semibold text-slate-900">{notFound ? 'Settlement not found' : 'Could not load the settlement'}</h1>
        <p className="mt-2 text-sm text-slate-600">{notFound ? 'The link may be wrong.' : codErrorMessage(settlement.error)}</p>
        <div className="mt-4 flex justify-center gap-2">
          <Link to="/cod/settlements" className="text-sm font-semibold text-indigo-600 hover:text-indigo-500">
            Back to settlements
          </Link>
          {!notFound && (
            <Button variant="secondary" onClick={() => void settlement.refetch()}>
              Try again
            </Button>
          )}
        </div>
      </div>
    )
  }
  return <SettlementDetail key={settlement.data.id} settlement={settlement.data} />
}

type OpenDialog = 'PAYMENT' | 'DISPUTE' | 'VOID' | null

function SettlementDetail({ settlement: s }: { settlement: Settlement }) {
  const pay = useRecordPayment(s.id)
  const action = useSettlementAction(s.id)
  const [dialog, setDialog] = useState<OpenDialog>(null)
  const [message, setMessage] = useState<{ tone: 'success' | 'error'; text: string } | null>(null)
  // One requestId per opened payment dialog: a double click records one payment.
  const [paymentRequestId, setPaymentRequestId] = useState(() => crypto.randomUUID())
  const can = (a: Settlement['allowedActions'][number]) => s.allowedActions.includes(a)

  function open(d: Exclude<OpenDialog, null>) {
    pay.reset()
    action.reset()
    if (d === 'PAYMENT') setPaymentRequestId(crypto.randomUUID())
    setDialog(d)
  }

  function onResolve() {
    setMessage(null)
    action.mutate(
      { action: 'RESOLVE' },
      {
        onSuccess: () => setMessage({ tone: 'success', text: 'Dispute resolved.' }),
        onError: (e) => setMessage({ tone: 'error', text: codErrorMessage(e, 'Could not resolve the dispute.') }),
      },
    )
  }

  const busy = pay.isPending || action.isPending
  const tone = differenceTone(s.difference)

  return (
    <div className="mx-auto max-w-5xl space-y-6">
      <Link to="/cod/settlements" className="inline-flex items-center gap-1 text-sm font-medium text-slate-600 hover:text-slate-900">
        <ArrowLeftIcon /> Settlements
      </Link>

      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <div className="flex flex-wrap items-center gap-2">
            <h1 className="text-2xl font-semibold tabular-nums text-slate-900">{s.number}</h1>
            <SettlementStatusBadge status={s.status} />
          </div>
          <p className="mt-1 text-sm text-slate-500">
            {COURIER_LABELS[s.provider]} · {formatPeriod(s.periodFrom, s.periodTo)} · by {s.createdBy.name}
            {s.providerReference && ` · ref ${s.providerReference}`}
          </p>
        </div>
        {s.allowedActions.length > 0 && (
          <div className="flex flex-wrap gap-2">
            {can('RECORD_PAYMENT') && (
              <Button disabled={busy} onClick={() => open('PAYMENT')}>
                Record payment
              </Button>
            )}
            {can('RESOLVE') && (
              <Button variant="secondary" loading={action.isPending && action.variables?.action === 'RESOLVE'} disabled={busy} onClick={onResolve}>
                Resolve dispute
              </Button>
            )}
            {can('DISPUTE') && (
              <Button variant="secondary" className="text-red-700" disabled={busy} onClick={() => open('DISPUTE')}>
                Dispute
              </Button>
            )}
            {can('VOID') && (
              <Button variant="secondary" disabled={busy} onClick={() => open('VOID')}>
                Void
              </Button>
            )}
          </div>
        )}
      </div>

      {message && <Alert tone={message.tone}>{message.text}</Alert>}
      {s.status === 'DISPUTED' && s.disputeReason && <Alert tone="error">Disputed: {s.disputeReason}</Alert>}
      {s.status === 'VOID' && (
        <Alert tone="info">Void{s.voidReason ? `: ${s.voidReason}` : ''}. Its shipments are unsettled again and can go into a new settlement.</Alert>
      )}

      {s.status !== 'VOID' && (
        <section className="grid gap-3 sm:grid-cols-3" aria-label="Amounts">
          <AmountTile label="Expected from courier" value={formatTaka(s.expectedAmount)} />
          <AmountTile label="Received" value={formatTaka(s.receivedAmount)} hint={s.receivedAt ? `last on ${formatDateTime(s.receivedAt)}` : 'nothing yet'} />
          <div
            className={cn(
              'rounded-xl border p-4',
              tone === 'short' ? 'border-red-200 bg-red-50' : tone === 'over' ? 'border-amber-200 bg-amber-50' : 'border-emerald-200 bg-emerald-50',
            )}
          >
            <p className="text-xs font-medium uppercase tracking-wide text-slate-600">Difference</p>
            <p className="mt-1 text-2xl">
              <DifferenceAmount difference={s.difference} />
            </p>
            <p className="text-xs text-slate-600">
              {tone === 'short' ? 'The courier still owes this.' : tone === 'over' ? 'The courier paid more than expected.' : 'Paid exactly.'}
            </p>
          </div>
        </section>
      )}

      <div className="grid gap-6 lg:grid-cols-[2fr_1fr]">
        <ItemsTable settlement={s} />
        <PaymentsList settlement={s} />
      </div>

      {s.notes && <p className="whitespace-pre-line rounded-xl border border-slate-200 bg-white p-4 text-sm text-slate-700">{s.notes}</p>}

      {dialog === 'PAYMENT' && (
        <RecordPaymentDialog
          open
          expected={s.expectedAmount}
          received={s.receivedAmount}
          busy={pay.isPending}
          error={pay.isError ? codErrorMessage(pay.error, 'Could not record the payment.') : null}
          onConfirm={(body) =>
            pay.mutate(
              { ...body, requestId: paymentRequestId },
              {
                onSuccess: () => {
                  setDialog(null)
                  setMessage({ tone: 'success', text: `Payment of ${formatTaka(body.amount)} recorded.` })
                },
              },
            )
          }
          onClose={() => setDialog(null)}
        />
      )}
      {dialog === 'DISPUTE' && (
        <ReasonDialog
          open
          title={`Dispute ${s.number}?`}
          intro="Use this when you disagree with the courier's numbers. Payments can still be recorded; resolve it once sorted out."
          label="What is wrong"
          placeholder="Courier says SD-104 was returned, but it was delivered"
          confirmLabel="Mark disputed"
          danger
          busy={action.isPending}
          error={action.isError ? codErrorMessage(action.error, 'Could not mark it disputed.') : null}
          onConfirm={(reason) => action.mutate({ action: 'DISPUTE', reason }, { onSuccess: () => { setDialog(null); setMessage({ tone: 'success', text: 'Marked disputed.' }) } })}
          onClose={() => setDialog(null)}
        />
      )}
      {dialog === 'VOID' && (
        <ReasonDialog
          open
          title={`Void ${s.number}?`}
          intro="Only for a settlement made by mistake. Its shipments become unsettled again."
          label="Reason"
          confirmLabel="Void settlement"
          danger
          busy={action.isPending}
          error={action.isError ? codErrorMessage(action.error, 'Could not void the settlement.') : null}
          onConfirm={(reason) => action.mutate({ action: 'VOID', reason }, { onSuccess: () => { setDialog(null); setMessage({ tone: 'success', text: 'Settlement voided.' }) } })}
          onClose={() => setDialog(null)}
        />
      )}
    </div>
  )
}

function AmountTile({ label, value, hint }: { label: string; value: string; hint?: string }) {
  return (
    <div className="rounded-xl border border-slate-200 bg-white p-4">
      <p className="text-xs font-medium uppercase tracking-wide text-slate-500">{label}</p>
      <p className="mt-1 text-2xl font-semibold tabular-nums text-slate-900">{value}</p>
      {hint && <p className="text-xs text-slate-500">{hint}</p>}
    </div>
  )
}

function ItemsTable({ settlement: s }: { settlement: Settlement }) {
  return (
    <section className="overflow-x-auto rounded-xl border border-slate-200 bg-white">
      <h2 className="border-b border-slate-200 px-4 py-3 font-semibold text-slate-900">
        Shipments <span className="font-normal text-slate-500">({s.items.length})</span>
      </h2>
      <table className="w-full text-left text-sm">
        <thead className="border-b border-slate-100 text-xs uppercase tracking-wide text-slate-500">
          <tr>
            <th className="px-4 py-2 font-medium">Order</th>
            <th className="hidden px-4 py-2 text-right font-medium sm:table-cell">Collected</th>
            <th className="hidden px-4 py-2 text-right font-medium sm:table-cell">Charges</th>
            <th className="px-4 py-2 text-right font-medium">Payout</th>
          </tr>
        </thead>
        <tbody className="divide-y divide-slate-100">
          {s.items.map((i) => {
            const charges = i.outcome === 'RETURNED' ? (i.returnFee ?? 0) : (i.courierCharge ?? 0) + (i.codFee ?? 0)
            return (
              <tr key={i.shipmentId}>
                <td className="whitespace-nowrap px-4 py-2">
                  <Link to={`/orders/${i.orderId}`} className="font-medium tabular-nums text-slate-900 hover:text-indigo-600">
                    {i.orderNumber}
                  </Link>
                  <span className={cn('ml-2 text-xs', i.outcome === 'RETURNED' ? 'text-red-700' : 'text-slate-500')}>{OUTCOME_LABELS[i.outcome]}</span>
                </td>
                <td className="hidden whitespace-nowrap px-4 py-2 text-right tabular-nums text-slate-700 sm:table-cell">
                  {i.outcome === 'DELIVERED' ? formatTaka(i.collectedAmount ?? i.codAmount) : '—'}
                </td>
                <td className="hidden whitespace-nowrap px-4 py-2 text-right tabular-nums text-slate-500 sm:table-cell">{formatTaka(charges)}</td>
                <td className={cn('whitespace-nowrap px-4 py-2 text-right font-medium tabular-nums', i.expectedPayout < 0 ? 'text-red-700' : 'text-slate-900')}>
                  {formatTaka(i.expectedPayout)}
                </td>
              </tr>
            )
          })}
        </tbody>
        <tfoot className="border-t border-slate-200">
          <tr>
            <td className="px-4 py-2 font-medium text-slate-900" colSpan={1}>
              Total
            </td>
            <td className="hidden sm:table-cell" colSpan={2} />
            <td className="whitespace-nowrap px-4 py-2 text-right font-semibold tabular-nums text-slate-900">{formatTaka(s.expectedAmount)}</td>
          </tr>
        </tfoot>
      </table>
    </section>
  )
}

function PaymentsList({ settlement: s }: { settlement: Settlement }) {
  return (
    <section className="h-fit rounded-xl border border-slate-200 bg-white p-4 text-sm">
      <h2 className="font-semibold text-slate-900">Payments</h2>
      {s.payments.length === 0 ? (
        <p className="mt-2 text-slate-500">No payment recorded yet.</p>
      ) : (
        <ul className="mt-2 divide-y divide-slate-100">
          {s.payments.map((p, i) => (
            <li key={`${p.recordedAt}-${i}`} className="py-2">
              <p className="flex justify-between gap-2">
                <span className="font-medium tabular-nums text-slate-900">{formatTaka(p.amount)}</span>
                <span className="text-slate-600">{PAYMENT_METHOD_LABELS[p.method]}</span>
              </p>
              <p className="text-xs text-slate-500">
                {formatDateTime(p.receivedAt)}
                {p.reference && ` · ${p.reference}`} · by {p.recordedBy.name}
              </p>
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}
