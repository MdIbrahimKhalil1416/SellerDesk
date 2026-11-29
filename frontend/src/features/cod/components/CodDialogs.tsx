import { useState, type FormEvent, type ReactNode } from 'react'
import { Alert } from '../../../components/ui/Alert'
import { Button } from '../../../components/ui/Button'
import { Modal } from '../../../components/ui/Modal'
import { MoneyInput } from '../../../components/ui/MoneyInput'
import { Select } from '../../../components/ui/Select'
import { TextArea } from '../../../components/ui/TextArea'
import { TextField } from '../../../components/ui/TextField'
import { formatTaka, parseTakaToPoisha, poishaToTakaInput } from '../../../lib/money'
import type { PaymentMethod, RecordPaymentRequest } from '../../../types/cod'
import { MAX_PAYMENT, MAX_REASON, PAYMENT_METHOD_OPTIONS } from '../codLabels'
import { DifferenceAmount } from './SettlementStatusBadge'

function DialogButtons({ busy, confirmLabel, danger, onCancel }: { busy: boolean; confirmLabel: string; danger?: boolean; onCancel: () => void }) {
  return (
    <div className="mt-5 flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
      <Button variant="secondary" onClick={onCancel} disabled={busy}>
        Back
      </Button>
      <Button
        type="submit"
        loading={busy}
        className={danger ? 'bg-red-600 hover:bg-red-500 focus-visible:outline-red-600 disabled:bg-red-400' : undefined}
      >
        {confirmLabel}
      </Button>
    </div>
  )
}

function ErrorBox({ error, details }: { error?: string | null; details?: string[] }) {
  if (!error) return null
  return (
    <Alert tone="error">
      {error}
      {details && details.length > 0 && (
        <ul className="mt-1 list-disc pl-5">
          {details.map((d) => (
            <li key={d}>{d}</li>
          ))}
        </ul>
      )}
    </Alert>
  )
}

/** Confirm a new settlement: how many shipments and what the courier should pay for them. */
export function CreateSettlementDialog({ open, count, expected, busy, error, errorDetails, onConfirm, onClose }: {
  open: boolean
  count: number
  /** Σ expected payouts of the selection, poisha (signed). */
  expected: number
  busy: boolean
  error?: string | null
  errorDetails?: string[]
  onConfirm: (body: { providerReference?: string; notes?: string }) => void
  onClose: () => void
}) {
  const [reference, setReference] = useState('')
  const [notes, setNotes] = useState('')

  function onSubmit(e: FormEvent) {
    e.preventDefault()
    onConfirm({ providerReference: reference.trim() || undefined, notes: notes.trim() || undefined })
  }

  return (
    <Modal open={open} title="Create settlement" onClose={onClose} busy={busy}>
      <form onSubmit={onSubmit} noValidate className="space-y-3">
        <p className="text-sm text-slate-600">
          {count} shipment{count === 1 ? '' : 's'} · the courier should pay <span className="font-semibold tabular-nums">{formatTaka(expected)}</span>.
          Each shipment can be in only one settlement.
        </p>
        <ErrorBox error={error} details={errorDetails} />
        <TextField
          label="Courier payout reference (optional)"
          maxLength={100}
          placeholder="Statement or transfer number"
          value={reference}
          onChange={(e) => setReference(e.target.value)}
          disabled={busy}
        />
        <TextArea label="Notes (optional)" rows={2} maxLength={1000} value={notes} onChange={(e) => setNotes(e.target.value)} disabled={busy} />
        <DialogButtons busy={busy} confirmLabel="Create settlement" onCancel={onClose} />
      </form>
    </Modal>
  )
}

/** Today as YYYY-MM-DD in the user's time zone (for a date input's default and max). */
function today(): string {
  const now = new Date()
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())}`
}

/** A day picked in a date input → an instant: now for today (never in the future), else midday that day. */
function receivedAtOf(day: string): string {
  return day === today() ? new Date().toISOString() : new Date(`${day}T12:00:00`).toISOString()
}

/**
 * Record money the courier paid. Shows, before saving, what the received total and the difference
 * will be. The server recomputes both; these numbers are only a preview.
 */
export function RecordPaymentDialog({ open, expected, received, busy, error, onConfirm, onClose }: {
  open: boolean
  expected: number
  received: number
  busy: boolean
  error?: string | null
  onConfirm: (body: Omit<RecordPaymentRequest, 'requestId'>) => void
  onClose: () => void
}) {
  const outstanding = expected - received
  const [amount, setAmount] = useState(() => (outstanding > 0 ? poishaToTakaInput(outstanding) : ''))
  const [day, setDay] = useState(today)
  const [method, setMethod] = useState<PaymentMethod>('BKASH')
  const [reference, setReference] = useState('')
  const [touched, setTouched] = useState(false)

  const poisha = parseTakaToPoisha(amount)
  const amountError = poisha === null ? 'Enter an amount like 1250 or 1250.50' : poisha < 1 ? 'Must be more than ৳0'
    : poisha > MAX_PAYMENT ? `At most ${formatTaka(MAX_PAYMENT)}` : undefined
  const dayError = !day ? 'Pick the day the money arrived' : day > today() ? 'Cannot be in the future' : undefined
  const after = poisha !== null && !amountError ? received + poisha : null

  function onSubmit(e: FormEvent) {
    e.preventDefault()
    setTouched(true)
    if (amountError || dayError || poisha === null) return
    onConfirm({ amount: poisha, receivedAt: receivedAtOf(day), method, reference: reference.trim() || undefined })
  }

  return (
    <Modal open={open} title="Record payment" onClose={onClose} busy={busy}>
      <form onSubmit={onSubmit} noValidate className="space-y-3">
        <ErrorBox error={error} />
        <dl className="grid grid-cols-[1fr_auto] gap-x-4 gap-y-1 rounded-lg bg-slate-50 p-3 text-sm">
          <dt className="text-slate-600">Expected</dt>
          <dd className="text-right tabular-nums text-slate-900">{formatTaka(expected)}</dd>
          <dt className="text-slate-600">Received so far</dt>
          <dd className="text-right tabular-nums text-slate-900">{formatTaka(received)}</dd>
          {after !== null && (
            <>
              <dt className="text-slate-600">After this payment</dt>
              <dd className="text-right tabular-nums font-medium text-slate-900">{formatTaka(after)}</dd>
              <dt className="text-slate-600">Difference</dt>
              <dd className="text-right">
                <DifferenceAmount difference={after - expected} />
              </dd>
            </>
          )}
        </dl>
        <MoneyInput label="Amount received, ৳" value={amount} onChange={(e) => setAmount(e.target.value)} error={touched ? amountError : undefined} disabled={busy} />
        <TextField label="Received on" type="date" max={today()} value={day} onChange={(e) => setDay(e.target.value)} error={touched ? dayError : undefined} disabled={busy} />
        <Select label="Paid by" value={method} onChange={(e) => setMethod(e.target.value as PaymentMethod)} options={PAYMENT_METHOD_OPTIONS} disabled={busy} />
        <TextField label="Transaction reference (optional)" maxLength={100} value={reference} onChange={(e) => setReference(e.target.value)} disabled={busy} />
        <DialogButtons busy={busy} confirmLabel="Record payment" onCancel={onClose} />
      </form>
    </Modal>
  )
}

/** A required reason (dispute, void). */
export function ReasonDialog({ open, title, intro, label, placeholder, confirmLabel, danger, busy, error, onConfirm, onClose }: {
  open: boolean
  title: string
  intro: ReactNode
  label: string
  placeholder?: string
  confirmLabel: string
  danger?: boolean
  busy: boolean
  error?: string | null
  onConfirm: (reason: string) => void
  onClose: () => void
}) {
  const [reason, setReason] = useState('')
  const [touched, setTouched] = useState(false)
  const trimmed = reason.trim()
  const invalid = !trimmed ? 'Enter a reason' : trimmed.length > MAX_REASON ? `At most ${MAX_REASON} characters` : undefined

  function onSubmit(e: FormEvent) {
    e.preventDefault()
    setTouched(true)
    if (!invalid) onConfirm(trimmed)
  }

  return (
    <Modal open={open} title={title} onClose={onClose} busy={busy}>
      <form onSubmit={onSubmit} noValidate className="space-y-3">
        <p className="text-sm text-slate-600">{intro}</p>
        <ErrorBox error={error} />
        <TextArea label={label} rows={3} value={reason} onChange={(e) => setReason(e.target.value)} placeholder={placeholder} error={touched ? invalid : undefined} />
        <DialogButtons busy={busy} confirmLabel={confirmLabel} danger={danger} onCancel={onClose} />
      </form>
    </Modal>
  )
}
