import { useState } from 'react'
import { useSearchParams } from 'react-router'
import { CashIcon, PlusIcon } from '../../components/icons'
import { Alert } from '../../components/ui/Alert'
import { Button } from '../../components/ui/Button'
import { ConfirmDialog } from '../../components/ui/ConfirmDialog'
import { Pagination } from '../../components/ui/Pagination'
import { Select } from '../../components/ui/Select'
import { cn } from '../../lib/cn'
import { formatTaka } from '../../lib/money'
import type { ArchivedFilter, Expense, ExpenseListParams } from '../../types/expense'
import { dhakaToday } from '../analytics/analyticsRange'
import { usePermissions } from '../auth/usePermissions'
import { ExpenseFormDialog } from './components/ExpenseFormDialog'
import { EXPENSE_CATEGORIES, EXPENSE_CATEGORY_LABELS, EXPENSE_CATEGORY_OPTIONS, expenseErrorMessage, formatDay } from './expenseLabels'
import { useArchiveExpense, useExpenseList } from './queries'

const PAGE_SIZE = 20
const DAY = /^\d{4}-\d{2}-\d{2}$/

const ARCHIVED_TABS: Array<{ value: ArchivedFilter; label: string }> = [
  { value: 'false', label: 'Active' },
  { value: 'true', label: 'Archived' },
  { value: 'all', label: 'All' },
]

/**
 * /expenses (PROFIT_VIEW or EXPENSE_MANAGE): the expense book. Filters live in the URL
 * (?archived=&category=&from=&to=&page=), newest expense date first; the total is for the whole
 * filter, not just this page. Adding, editing and archiving need EXPENSE_MANAGE.
 */
export function ExpenseListPage() {
  const { can } = usePermissions()
  const canManage = can('EXPENSE_MANAGE')
  const [searchParams, setSearchParams] = useSearchParams()
  const archived = ARCHIVED_TABS.find((t) => t.value === searchParams.get('archived'))?.value ?? 'false'
  const category = EXPENSE_CATEGORIES.find((c) => c === searchParams.get('category'))
  const from = DAY.test(searchParams.get('from') ?? '') ? (searchParams.get('from') ?? undefined) : undefined
  const to = DAY.test(searchParams.get('to') ?? '') ? (searchParams.get('to') ?? undefined) : undefined
  const params: ExpenseListParams = {
    archived,
    category,
    from,
    to,
    page: Math.max(0, Number(searchParams.get('page')) || 0),
    size: PAGE_SIZE,
  }
  const datesBackwards = !!from && !!to && from > to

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

  const list = useExpenseList(params)
  const page = list.data
  const [editing, setEditing] = useState<Expense | 'new' | null>(null)
  const [archiving, setArchiving] = useState<Expense | null>(null)
  const archive = useArchiveExpense()
  const filtered = !!category || !!from || !!to || archived !== 'false'

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div>
          <h1 className="text-2xl font-semibold text-slate-900">Expenses</h1>
          {page && (
            <p className="text-sm text-slate-500">
              {page.totalElements} expense{page.totalElements === 1 ? '' : 's'} · {formatTaka(page.totalAmount)} in total
            </p>
          )}
        </div>
        {canManage && (
          <Button onClick={() => setEditing('new')}>
            <PlusIcon /> Add expense
          </Button>
        )}
      </div>

      <div className="flex flex-wrap items-end gap-3">
        <div className="w-full sm:w-48">
          <Select
            label="Category"
            value={category ?? ''}
            onChange={(e) => setParams({ category: e.target.value })}
            options={[{ value: '', label: 'All categories' }, ...EXPENSE_CATEGORY_OPTIONS]}
          />
        </div>
        <DateFilter label="From" value={from ?? ''} onChange={(v) => setParams({ from: v })} />
        <DateFilter label="To" value={to ?? ''} onChange={(v) => setParams({ to: v })} />
        {(from || to) && (
          <Button variant="ghost" onClick={() => setParams({ from: null, to: null })}>
            Clear dates
          </Button>
        )}
      </div>
      {datesBackwards && <p className="text-sm text-red-700">The “From” date must not be after the “To” date.</p>}

      <div className="-mx-4 overflow-x-auto px-4 sm:mx-0 sm:px-0" role="tablist" aria-label="Archived">
        <div className="flex min-w-max gap-1 border-b border-slate-200">
          {ARCHIVED_TABS.map((tab) => (
            <button
              key={tab.value}
              type="button"
              role="tab"
              aria-selected={archived === tab.value}
              onClick={() => setParams({ archived: tab.value === 'false' ? null : tab.value })}
              className={cn(
                '-mb-px border-b-2 px-3 py-2 text-sm font-medium transition',
                archived === tab.value ? 'border-indigo-600 text-indigo-700' : 'border-transparent text-slate-500 hover:text-slate-800',
              )}
            >
              {tab.label}
            </button>
          ))}
        </div>
      </div>

      {archive.isError && <Alert tone="error">{expenseErrorMessage(archive.error, 'Could not archive the expense.')}</Alert>}

      {list.isPending ? (
        <ListSkeleton />
      ) : list.isError ? (
        <Alert tone="error">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <span>{expenseErrorMessage(list.error, 'Could not load expenses.')}</span>
            <Button variant="secondary" onClick={() => void list.refetch()}>
              Try again
            </Button>
          </div>
        </Alert>
      ) : !page ? null : page.content.length === 0 ? (
        <div className="flex flex-col items-center rounded-xl border border-dashed border-slate-300 bg-white px-6 py-12 text-center">
          <span className="mb-3 rounded-full bg-indigo-50 p-3 text-indigo-600">
            <CashIcon />
          </span>
          <h2 className="font-semibold text-slate-900">{filtered ? 'No expenses match' : 'No expenses yet'}</h2>
          <p className="mt-1 max-w-sm text-sm text-slate-500">
            {filtered
              ? 'Try another category, date range or tab.'
              : canManage
                ? 'Record what the shop spends (ads, packaging, salary, rent) to see your real profit.'
                : 'Expenses recorded by the shop owner or accountant appear here.'}
          </p>
          {!filtered && canManage && (
            <Button className="mt-4" onClick={() => setEditing('new')}>
              <PlusIcon /> Add expense
            </Button>
          )}
        </div>
      ) : (
        <div className={list.isFetching ? 'opacity-60 transition-opacity' : undefined} aria-busy={list.isFetching}>
          <ExpenseTable expenses={page.content} canManage={canManage} onEdit={setEditing} onArchive={setArchiving} />
          <ExpenseCards expenses={page.content} canManage={canManage} onEdit={setEditing} onArchive={setArchiving} />
          <Pagination
            page={page.page}
            totalPages={page.totalPages}
            loading={list.isFetching}
            onPage={(p) => setParams({ page: p === 0 ? null : String(p) }, false)}
          />
        </div>
      )}

      {editing && <ExpenseFormDialog key={editing === 'new' ? 'new' : editing.id} expense={editing === 'new' ? undefined : editing} onClose={() => setEditing(null)} />}

      <ConfirmDialog
        open={!!archiving}
        title="Archive this expense?"
        confirmLabel="Archive"
        danger
        loading={archive.isPending}
        onCancel={() => setArchiving(null)}
        onConfirm={() => archiving && archive.mutate(archiving.id, { onSettled: () => setArchiving(null) })}
      >
        {archiving && (
          <>
            {EXPENSE_CATEGORY_LABELS[archiving.category]}, {formatTaka(archiving.amount)} on {formatDay(archiving.expenseDate)}. It stops
            counting in every total and profit number. It stays visible under “Archived”, and it cannot be edited afterwards.
          </>
        )}
      </ConfirmDialog>
    </div>
  )
}

function DateFilter({ label, value, onChange }: { label: string; value: string; onChange: (v: string) => void }) {
  return (
    <label className="text-sm text-slate-700">
      <span className="mb-1.5 block font-medium">{label}</span>
      <input
        type="date"
        value={value}
        max={dhakaToday()}
        onChange={(e) => onChange(e.target.value)}
        className="rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm shadow-sm"
      />
    </label>
  )
}

interface RowActions {
  canManage: boolean
  onEdit: (e: Expense) => void
  onArchive: (e: Expense) => void
}

function Actions({ expense, canManage, onEdit, onArchive }: RowActions & { expense: Expense }) {
  if (!canManage || expense.archived) return null
  return (
    <div className="flex justify-end gap-1">
      <Button variant="ghost" onClick={() => onEdit(expense)} aria-label={`Edit ${EXPENSE_CATEGORY_LABELS[expense.category]} expense of ${formatDay(expense.expenseDate)}`}>
        Edit
      </Button>
      <Button variant="ghost" onClick={() => onArchive(expense)} aria-label={`Archive ${EXPENSE_CATEGORY_LABELS[expense.category]} expense of ${formatDay(expense.expenseDate)}`}>
        Archive
      </Button>
    </div>
  )
}

function ExpenseTable({ expenses, ...actions }: RowActions & { expenses: Expense[] }) {
  return (
    <div className="hidden overflow-x-auto rounded-xl border border-slate-200 bg-white md:block">
      <table className="w-full text-left text-sm">
        <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase tracking-wide text-slate-500">
          <tr>
            <th className="px-4 py-3 font-medium">Date</th>
            <th className="px-4 py-3 font-medium">Category</th>
            <th className="px-4 py-3 text-right font-medium">Amount</th>
            <th className="px-4 py-3 font-medium">Note</th>
            <th className="px-4 py-3 font-medium">Recorded by</th>
            <th className="px-4 py-3">
              <span className="sr-only">Actions</span>
            </th>
          </tr>
        </thead>
        <tbody className="divide-y divide-slate-100">
          {expenses.map((e) => (
            <tr key={e.id} className={cn('hover:bg-slate-50', e.archived && 'text-slate-500')}>
              <td className="whitespace-nowrap px-4 py-3 tabular-nums">{formatDay(e.expenseDate)}</td>
              <td className="px-4 py-3">
                {EXPENSE_CATEGORY_LABELS[e.category]}
                {e.archived && <span className="ml-2 rounded bg-slate-100 px-1.5 py-0.5 text-xs text-slate-600">Archived</span>}
              </td>
              <td className={cn('whitespace-nowrap px-4 py-3 text-right font-medium tabular-nums', e.archived ? 'line-through' : 'text-slate-900')}>
                {formatTaka(e.amount)}
              </td>
              <td className="max-w-xs truncate px-4 py-3 text-slate-600" title={e.note ?? undefined}>
                {e.note ?? '—'}
              </td>
              <td className="px-4 py-3 text-slate-600">{e.updatedByName ?? e.createdByName}</td>
              <td className="px-4 py-2">
                <Actions expense={e} {...actions} />
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

function ExpenseCards({ expenses, ...actions }: RowActions & { expenses: Expense[] }) {
  return (
    <ul className="space-y-2 md:hidden">
      {expenses.map((e) => (
        <li key={e.id} className="rounded-xl border border-slate-200 bg-white p-3">
          <div className="flex items-start justify-between gap-2">
            <div>
              <p className="font-medium text-slate-900">
                {EXPENSE_CATEGORY_LABELS[e.category]}
                {e.archived && <span className="ml-2 rounded bg-slate-100 px-1.5 py-0.5 text-xs font-normal text-slate-600">Archived</span>}
              </p>
              <p className="text-xs tabular-nums text-slate-500">{formatDay(e.expenseDate)}</p>
            </div>
            <p className={cn('font-semibold tabular-nums', e.archived ? 'text-slate-500 line-through' : 'text-slate-900')}>{formatTaka(e.amount)}</p>
          </div>
          {e.note && <p className="mt-1 text-sm text-slate-600">{e.note}</p>}
          <Actions expense={e} {...actions} />
        </li>
      ))}
    </ul>
  )
}

function ListSkeleton() {
  return (
    <div className="space-y-2" role="status" aria-label="Loading expenses">
      {Array.from({ length: 5 }, (_, i) => (
        <div key={i} className="animate-pulse space-y-2 rounded-xl border border-slate-200 bg-white p-3">
          <div className="h-3 w-1/4 rounded bg-slate-200" />
          <div className="h-3 w-1/3 rounded bg-slate-100" />
        </div>
      ))}
    </div>
  )
}
