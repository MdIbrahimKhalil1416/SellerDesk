import { useState } from 'react'
import { Link, useParams } from 'react-router'
import { Alert } from '../../components/ui/Alert'
import { Button } from '../../components/ui/Button'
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
import { Table, TBody, Td, Th, THead, Tr } from '../../components/ui/Table'
import { DetailSkeleton } from '../../components/ui/Skeleton'
import { ResourceError } from '../../components/ui/EmptyState'
import { PageHeader } from '../../components/ui/PageHeader'
import { useBreadcrumb } from '../../layouts/breadcrumbStore'

/** /cod/settlements/:id (COD_VIEW). */
export function SettlementDetailPage() {
  const { id = '' } = useParams()
  const settlement = useSettlement(id)

  if (settlement.isPending) return <DetailSkeleton label="Loading settlement" />
  if (settlement.isError) {
    return (
      <ResourceError
        notFound={getApiError(settlement.error)?.code === 'NOT_FOUND'}
        what="settlement"
        message={codErrorMessage(settlement.error)}
        back={{ to: '/cod/settlements', label: 'Back to settlements' }}
        onRetry={() => void settlement.refetch()}
        retrying={settlement.isFetching}
      />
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
  useBreadcrumb(s.number)
  const tone = differenceTone(s.difference)

  return (
    <div className="mx-auto max-w-6xl space-y-5">
      <PageHeader
        back={{ to: '/cod/settlements', label: 'Settlements' }}
        title={<span className="tabular-nums">{s.number}</span>}
        meta={<SettlementStatusBadge status={s.status} />}
        description={`${COURIER_LABELS[s.provider]} · ${formatPeriod(s.periodFrom, s.periodTo)} · by ${s.createdBy.name}${s.providerReference ? ` · ref ${s.providerReference}` : ''}`}
        className="mb-0"
        actions={
          s.allowedActions.length > 0 && (
          <>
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
              <Button variant="secondary" className="text-danger" disabled={busy} onClick={() => open('DISPUTE')}>
                Dispute
              </Button>
            )}
            {can('VOID') && (
              <Button variant="secondary" disabled={busy} onClick={() => open('VOID')}>
                Void
              </Button>
            )}
          </>
          )
        }
      />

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
              'rounded-lg border p-4',
              tone === 'short' ? 'border-danger-border bg-danger-soft' : tone === 'over' ? 'border-warning-border bg-warning-soft' : 'border-success-border bg-success-soft',
            )}
          >
            <p className="text-xs font-medium uppercase tracking-wide text-fg-muted">Difference</p>
            <p className="mt-1 text-2xl">
              <DifferenceAmount difference={s.difference} />
            </p>
            <p className="text-xs text-fg-muted">
              {tone === 'short' ? 'The courier still owes this.' : tone === 'over' ? 'The courier paid more than expected.' : 'Paid exactly.'}
            </p>
          </div>
        </section>
      )}

      <div className="grid gap-6 lg:grid-cols-[2fr_1fr]">
        <ItemsTable settlement={s} />
        <PaymentsList settlement={s} />
      </div>

      {s.notes && <p className="whitespace-pre-line rounded-lg border border-border bg-surface p-4 text-sm text-fg">{s.notes}</p>}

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
    <div className="rounded-lg border border-border bg-surface p-4">
      <p className="text-xs font-medium uppercase tracking-wide text-fg-muted">{label}</p>
      <p className="mt-1 text-2xl font-semibold tabular-nums text-fg">{value}</p>
      {hint && <p className="text-xs text-fg-muted">{hint}</p>}
    </div>
  )
}

function ItemsTable({ settlement: s }: { settlement: Settlement }) {
  return (
    <section className="overflow-x-auto rounded-lg border border-border bg-surface">
      <h2 className="border-b border-border px-4 py-3 font-semibold text-fg">
        Shipments <span className="font-normal text-fg-muted">({s.items.length})</span>
      </h2>
      <Table>
        <THead>
          <tr>
            <Th>Order</Th>
            <Th numeric className="hidden sm:table-cell">Collected</Th>
            <Th numeric className="hidden sm:table-cell">Charges</Th>
            <Th numeric>Payout</Th>
          </tr>
        </THead>
        <TBody>
          {s.items.map((i) => {
            const charges = i.outcome === 'RETURNED' ? (i.returnFee ?? 0) : (i.courierCharge ?? 0) + (i.codFee ?? 0)
            return (
              <Tr key={i.shipmentId}>
                <Td className="whitespace-nowrap">
                  <Link to={`/orders/${i.orderId}`} className="font-medium tabular-nums text-fg hover:text-primary">
                    {i.orderNumber}
                  </Link>
                  <span className={cn('ml-2 text-xs', i.outcome === 'RETURNED' ? 'text-danger' : 'text-fg-muted')}>{OUTCOME_LABELS[i.outcome]}</span>
                </Td>
                <Td numeric className="hidden whitespace-nowrap text-fg sm:table-cell">
                  {i.outcome === 'DELIVERED' ? formatTaka(i.collectedAmount ?? i.codAmount) : '—'}
                </Td>
                <Td numeric className="hidden whitespace-nowrap text-fg-muted sm:table-cell">{formatTaka(charges)}</Td>
                <Td numeric className={cn('whitespace-nowrap', i.expectedPayout < 0 ? 'text-danger' : 'text-fg')}>
                  {formatTaka(i.expectedPayout)}
                </Td>
              </Tr>
            )
          })}
        </TBody>
        <tfoot className="border-t border-border">
          <tr>
            <Td className="text-fg" colSpan={1}>
              Total
            </Td>
            <Td className="hidden sm:table-cell" colSpan={2} />
            <Td numeric className="whitespace-nowrap font-semibold text-fg">{formatTaka(s.expectedAmount)}</Td>
          </tr>
        </tfoot>
      </Table>
    </section>
  )
}

function PaymentsList({ settlement: s }: { settlement: Settlement }) {
  return (
    <section className="h-fit rounded-lg border border-border bg-surface p-4 text-sm">
      <h2 className="font-semibold text-fg">Payments</h2>
      {s.payments.length === 0 ? (
        <p className="mt-2 text-fg-muted">No payment recorded yet.</p>
      ) : (
        <ul className="mt-2 divide-y divide-border">
          {s.payments.map((p, i) => (
            <li key={`${p.recordedAt}-${i}`} className="py-2">
              <p className="flex justify-between gap-2">
                <span className="font-medium tabular-nums text-fg">{formatTaka(p.amount)}</span>
                <span className="text-fg-muted">{PAYMENT_METHOD_LABELS[p.method]}</span>
              </p>
              <p className="text-xs text-fg-muted">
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
