import { useState, type FormEvent } from 'react'
import { Alert } from '../../../components/ui/Alert'
import { Button } from '../../../components/ui/Button'
import { Modal } from '../../../components/ui/Modal'
import { MoneyInput } from '../../../components/ui/MoneyInput'
import { Select } from '../../../components/ui/Select'
import { TextArea } from '../../../components/ui/TextArea'
import { formatTaka, parseTakaToPoisha, poishaToTakaInput } from '../../../lib/money'
import type { OrderItem } from '../../../types/order'
import type { CloseReturnRequest, CreateReturnRequest, ReturnReason } from '../../../types/return'
import { MAX_LOSS, MAX_NOTES, parseCount, RETURN_REASON_OPTIONS } from '../returnLabels'
import { CountInput } from './CountInput'

function DialogButtons({ busy, confirmLabel, onCancel }: { busy: boolean; confirmLabel: string; onCancel: () => void }) {
  return (
    <div className="mt-5 flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
      <Button variant="secondary" onClick={onCancel} disabled={busy}>
        Back
      </Button>
      <Button type="submit" loading={busy}>
        {confirmLabel}
      </Button>
    </div>
  )
}

/** "" → null (not given), else poisha within 0–MAX_LOSS, or an error message. */
function parseLoss(text: string): { value: number | null; error?: string } {
  if (!text.trim()) return { value: null }
  const poisha = parseTakaToPoisha(text)
  if (poisha === null) return { value: null, error: 'Enter an amount like 60 or 60.50' }
  if (poisha > MAX_LOSS) return { value: null, error: `At most ${formatTaka(MAX_LOSS)}` }
  return { value: poisha }
}

/**
 * Manual return from the order page: which units come back and why. Only items that still have
 * returnable units are listed. Nothing is restocked yet: that happens when the return is received.
 *
 * @param itemErrors line index of the last request → server message, e.g. "TEE-M: ordered 3, already returned 2, requested 2"
 */
export function CreateReturnDialog({ open, items, busy, error, itemErrors, onConfirm, onClose }: {
  open: boolean
  items: OrderItem[]
  busy: boolean
  error?: string | null
  itemErrors?: Map<number, string>
  onConfirm: (body: CreateReturnRequest) => void
  onClose: () => void
}) {
  const returnable = items.filter((i) => i.returnableQuantity > 0)
  // One requestId per open dialog: a double click or a retry after a timeout creates one return.
  const [requestId] = useState(() => crypto.randomUUID())
  const [reason, setReason] = useState<ReturnReason>('WRONG_ITEM')
  const [notes, setNotes] = useState('')
  const [loss, setLoss] = useState('')
  const [counts, setCounts] = useState<Record<string, string>>(() => Object.fromEntries(returnable.map((i) => [i.variantId, '0'])))
  const [touched, setTouched] = useState(false)
  /** Variant ids in the order they were sent, to match the server's `items[i]` errors to rows. */
  const [sentOrder, setSentOrder] = useState<string[]>([])

  const trimmedNotes = notes.trim()
  const notesError = reason === 'OTHER' && !trimmedNotes ? 'Explain the reason' : trimmedNotes.length > MAX_NOTES ? `At most ${MAX_NOTES} characters` : undefined
  const lossParsed = parseLoss(loss)
  const lines = returnable.map((item) => ({ item, quantity: parseCount(counts[item.variantId] ?? '', item.returnableQuantity) }))
  const anyInvalidCount = lines.some((l) => l.quantity === null)
  const chosen = lines.filter((l) => (l.quantity ?? 0) > 0)
  const nothingChosen = chosen.length === 0

  function onSubmit(e: FormEvent) {
    e.preventDefault()
    setTouched(true)
    if (notesError || lossParsed.error || anyInvalidCount || nothingChosen) return
    setSentOrder(chosen.map((l) => l.item.variantId))
    onConfirm({
      requestId,
      reason,
      items: chosen.map((l) => ({ variantId: l.item.variantId, quantity: l.quantity ?? 0 })),
      notes: trimmedNotes || undefined,
      returnShippingLoss: lossParsed.value ?? undefined,
    })
  }

  return (
    <Modal open={open} title="Create a return" onClose={onClose} busy={busy}>
      <form onSubmit={onSubmit} noValidate className="space-y-3">
        <p className="text-sm text-slate-600">Choose what the customer sends back. Stock changes only when you receive the parcel.</p>
        {error && <Alert tone="error">{error}</Alert>}
        <fieldset>
          <legend className="text-sm font-medium text-slate-700">Units coming back</legend>
          <ul className="mt-2 divide-y divide-slate-100 rounded-lg border border-slate-200">
            {returnable.map((item) => {
              const sentIndex = sentOrder.indexOf(item.variantId)
              const serverError = sentIndex >= 0 ? itemErrors?.get(sentIndex) : undefined
              const value = counts[item.variantId] ?? ''
              const invalid = touched && parseCount(value, item.returnableQuantity) === null
              return (
                <li key={item.variantId} className="flex items-center gap-3 px-3 py-2 text-sm">
                  <span className="min-w-0 flex-1">
                    <span className="block truncate font-medium text-slate-900">{item.productName}</span>
                    <span className="text-xs text-slate-500">
                      {item.variantName} · {item.sku} · up to {item.returnableQuantity}
                    </span>
                    {(serverError || invalid) && (
                      <span className="block text-xs text-red-700">{serverError ?? `Enter 0–${item.returnableQuantity}`}</span>
                    )}
                  </span>
                  <CountInput
                    label={`Units of ${item.sku} coming back`}
                    value={value}
                    onChange={(e) => setCounts((c) => ({ ...c, [item.variantId]: e.target.value }))}
                    invalid={invalid || !!serverError}
                    disabled={busy}
                  />
                </li>
              )
            })}
          </ul>
          {touched && nothingChosen && !anyInvalidCount && <p className="mt-1 text-sm text-red-700">Choose at least one unit.</p>}
        </fieldset>
        <Select label="Reason" value={reason} onChange={(e) => setReason(e.target.value as ReturnReason)} options={RETURN_REASON_OPTIONS} disabled={busy} />
        <TextArea
          label={reason === 'OTHER' ? 'Notes' : 'Notes (optional)'}
          rows={2}
          value={notes}
          onChange={(e) => setNotes(e.target.value)}
          error={touched ? notesError : undefined}
          disabled={busy}
        />
        <MoneyInput
          label="Return shipping loss, ৳ (optional)"
          value={loss}
          onChange={(e) => setLoss(e.target.value)}
          error={touched ? lossParsed.error : undefined}
          hint="Can be entered later, before closing."
          disabled={busy}
        />
        <DialogButtons busy={busy} confirmLabel="Create return" onCancel={onClose} />
      </form>
    </Modal>
  )
}

/**
 * Close a return: the money side is settled. The loss is required (prefilled when known). A
 * return that was never received (parcel lost) also needs a note; nothing is restocked then.
 */
export function CloseReturnDialog({ open, neverReceived, currentLoss, busy, error, onConfirm, onClose }: {
  open: boolean
  neverReceived: boolean
  currentLoss: number | null
  busy: boolean
  error?: string | null
  onConfirm: (body: CloseReturnRequest) => void
  onClose: () => void
}) {
  const [loss, setLoss] = useState(() => poishaToTakaInput(currentLoss))
  const [notes, setNotes] = useState('')
  const [touched, setTouched] = useState(false)
  const lossParsed = parseLoss(loss)
  const lossError = lossParsed.error ?? (lossParsed.value === null ? 'Enter the loss (0 if there was none)' : undefined)
  const trimmed = notes.trim()
  const notesError = neverReceived && !trimmed ? 'Say why the parcel never arrived' : trimmed.length > MAX_NOTES ? `At most ${MAX_NOTES} characters` : undefined

  function onSubmit(e: FormEvent) {
    e.preventDefault()
    setTouched(true)
    if (lossError || notesError) return
    onConfirm({ returnShippingLoss: lossParsed.value ?? undefined, notes: trimmed || undefined })
  }

  return (
    <Modal open={open} title="Close the return?" onClose={onClose} busy={busy}>
      <form onSubmit={onSubmit} noValidate className="space-y-3">
        <p className="text-sm text-slate-600">
          {neverReceived
            ? 'The parcel was never received: nothing goes back on the shelf, and these units cannot be returned again.'
            : 'After closing, nothing about this return can change.'}
        </p>
        {error && <Alert tone="error">{error}</Alert>}
        <MoneyInput
          label="Return shipping loss, ৳"
          value={loss}
          onChange={(e) => setLoss(e.target.value)}
          error={touched ? lossError : undefined}
          hint="What the courier charged for bringing it back."
          disabled={busy}
        />
        <TextArea
          label={neverReceived ? 'Notes' : 'Notes (optional)'}
          rows={2}
          value={notes}
          onChange={(e) => setNotes(e.target.value)}
          placeholder={neverReceived ? 'Courier lost the parcel' : undefined}
          error={touched ? notesError : undefined}
          disabled={busy}
        />
        <DialogButtons busy={busy} confirmLabel="Close return" onCancel={onClose} />
      </form>
    </Modal>
  )
}
