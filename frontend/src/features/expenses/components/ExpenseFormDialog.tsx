import { useState, type FormEvent } from 'react'
import { Alert } from '../../../components/ui/Alert'
import { Button } from '../../../components/ui/Button'
import { Modal } from '../../../components/ui/Modal'
import { MoneyInput } from '../../../components/ui/MoneyInput'
import { Select } from '../../../components/ui/Select'
import { TextArea } from '../../../components/ui/TextArea'
import { TextField } from '../../../components/ui/TextField'
import { fieldErrorsOf } from '../../../lib/apiError'
import { poishaToTakaInput } from '../../../lib/money'
import type { Expense, ExpenseCategory } from '../../../types/expense'
import { dhakaToday } from '../../analytics/analyticsRange'
import {
  EARLIEST_EXPENSE_DAY,
  EXPENSE_CATEGORY_OPTIONS,
  expenseErrorMessage,
  MAX_EXPENSE_NOTE,
  parseExpenseAmount,
} from '../expenseLabels'
import { useCreateExpense, useUpdateExpense } from '../queries'

/**
 * Record a new expense, or edit one (`expense` given). The amount is typed in taka and sent in
 * poisha; the date is a Bangladesh day and cannot be in the future. An edit sends only what changed,
 * with the version the form loaded (someone else's change in between → a clear message, no overwrite).
 */
export function ExpenseFormDialog({ expense, onClose }: { expense?: Expense; onClose: () => void }) {
  const today = dhakaToday()
  const create = useCreateExpense()
  const update = useUpdateExpense()
  const mutation = expense ? update : create
  const busy = mutation.isPending

  // One requestId per open form: a double click or a retry after a timeout records one expense.
  const [requestId] = useState(() => crypto.randomUUID())
  const [category, setCategory] = useState<ExpenseCategory>(expense?.category ?? 'ADS')
  const [amount, setAmount] = useState(poishaToTakaInput(expense?.amount))
  const [date, setDate] = useState(expense?.expenseDate ?? today)
  const [note, setNote] = useState(expense?.note ?? '')
  const [touched, setTouched] = useState(false)

  const parsed = parseExpenseAmount(amount)
  const trimmedNote = note.trim()
  const dateError = !/^\d{4}-\d{2}-\d{2}$/.test(date)
    ? 'Pick a date'
    : date > today
      ? 'Cannot be in the future'
      : date < EARLIEST_EXPENSE_DAY
        ? 'Must be 2020 or later'
        : undefined
  const noteError =
    category === 'OTHER' && !trimmedNote ? 'Say what this was for' : trimmedNote.length > MAX_EXPENSE_NOTE ? `At most ${MAX_EXPENSE_NOTE} characters` : undefined
  const serverFields = mutation.isError ? fieldErrorsOf(mutation.error) : {}
  const serverMessage = mutation.isError ? expenseErrorMessage(mutation.error, 'Could not save the expense.') : null

  function onSubmit(e: FormEvent) {
    e.preventDefault()
    setTouched(true)
    if (parsed.error || dateError || noteError || parsed.value === null) return
    const done = { onSuccess: onClose }
    if (!expense) {
      create.mutate({ requestId, category, amount: parsed.value, expenseDate: date, note: trimmedNote || undefined }, done)
      return
    }
    update.mutate(
      {
        id: expense.id,
        body: {
          category: category !== expense.category ? category : undefined,
          amount: parsed.value !== expense.amount ? parsed.value : undefined,
          expenseDate: date !== expense.expenseDate ? date : undefined,
          // "" clears the note on the server.
          note: trimmedNote !== (expense.note ?? '') ? trimmedNote : undefined,
          version: expense.version,
        },
      },
      done,
    )
  }

  return (
    <Modal open title={expense ? 'Edit expense' : 'Add expense'} onClose={onClose} busy={busy}>
      <form onSubmit={onSubmit} noValidate className="space-y-3">
        {serverMessage && <Alert tone="error">{serverMessage}</Alert>}
        <Select
          label="Category"
          value={category}
          onChange={(e) => setCategory(e.target.value as ExpenseCategory)}
          options={EXPENSE_CATEGORY_OPTIONS}
          disabled={busy}
        />
        <MoneyInput
          label="Amount, ৳"
          value={amount}
          onChange={(e) => setAmount(e.target.value)}
          error={(touched ? parsed.error : undefined) ?? serverFields.amount}
          disabled={busy}
          required
        />
        <TextField
          label="Date"
          type="date"
          value={date}
          min={EARLIEST_EXPENSE_DAY}
          max={today}
          onChange={(e) => setDate(e.target.value)}
          error={(touched ? dateError : undefined) ?? serverFields.expenseDate}
          hint="The day the money was spent (Bangladesh time)."
          disabled={busy}
          required
        />
        <TextArea
          label={category === 'OTHER' ? 'Note' : 'Note (optional)'}
          rows={2}
          value={note}
          onChange={(e) => setNote(e.target.value)}
          error={(touched ? noteError : undefined) ?? serverFields.note}
          disabled={busy}
        />
        <div className="mt-5 flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
          <Button variant="secondary" onClick={onClose} disabled={busy}>
            Cancel
          </Button>
          <Button type="submit" loading={busy}>
            {expense ? 'Save changes' : 'Add expense'}
          </Button>
        </div>
      </form>
    </Modal>
  )
}
