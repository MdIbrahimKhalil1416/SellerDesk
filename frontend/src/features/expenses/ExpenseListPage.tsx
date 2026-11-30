import { useState } from 'react'
import { useSearchParams } from 'react-router'
import { PlusIcon } from '../../components/icons'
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
import { Table, TBody, Td, Th, THead, Tr } from '../../components/ui/Table'
import { ErrorState } from '../../components/ui/EmptyState'
import { ListSkeleton } from '../../components/ui/Skeleton'
import { PageHeader } from '../../components/ui/PageHeader'
import { Tabs } from '../../components/ui/Tabs'
import { EmptyState } from '../../components/ui/EmptyState'
import { ReceiptIcon } from '../../components/icons'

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
      <PageHeader
        title="Expenses"
        description={page ? `${page.totalElements} expense${page.totalElements === 1 ? '' : 's'} · ${formatTaka(page.totalAmount)} in total` : undefined}
        actions={
          canManage && (
            <Button onClick={() => setEditing('new')}>
              <PlusIcon /> Add expense
            </Button>
          )
        }
        className="mb-0"
      />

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
      {datesBackwards && <p className="text-sm text-danger">The “From” date must not be after the “To” date.</p>}

      <Tabs label="Archived" value={archived} onChange={(v) => setParams({ archived: v === 'false' ? null : v })} items={ARCHIVED_TABS} />

      {archive.isError && <Alert tone="error">{expenseErrorMessage(archive.error, 'Could not archive the expense.')}</Alert>}

      {list.isPending ? (
        <ListSkeleton label="Loading expenses" />
      ) : list.isError ? (
        <ErrorState message={expenseErrorMessage(list.error, 'Could not load expenses.')} onRetry={() => void list.refetch()} retrying={list.isFetching} />
      ) : !page ? null : page.content.length === 0 ? (
        <EmptyState
          icon={<ReceiptIcon />}
          title={filtered ? 'No expenses match' : 'No expenses yet'}
          text={
            filtered
              ? 'Try another category, date range or tab.'
              : canManage
                ? 'Record what the shop spends (ads, packaging, salary, rent) to see your real profit.'
                : 'Expenses recorded by the shop owner or accountant appear here.'
          }
          action={
            !filtered &&
            canManage && (
              <Button onClick={() => setEditing('new')}>
                <PlusIcon /> Add expense
              </Button>
            )
          }
        />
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
    <label className="text-sm text-fg">
      <span className="mb-1.5 block font-medium">{label}</span>
      <input
        type="date"
        value={value}
        max={dhakaToday()}
        onChange={(e) => onChange(e.target.value)}
        className="rounded-lg border border-border-strong bg-surface px-3 py-2 text-sm shadow-xs"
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
    <div className="hidden overflow-x-auto rounded-lg border border-border bg-surface md:block">
      <Table>
        <THead>
          <tr>
            <Th>Date</Th>
            <Th>Category</Th>
            <Th numeric>Amount</Th>
            <Th>Note</Th>
            <Th>Recorded by</Th>
            <Th>
              <span className="sr-only">Actions</span>
            </Th>
          </tr>
        </THead>
        <TBody>
          {expenses.map((e) => (
            <Tr key={e.id} className={cn('', e.archived && 'text-fg-muted')}>
              <Td className="whitespace-nowrap">{formatDay(e.expenseDate)}</Td>
              <Td>
                {EXPENSE_CATEGORY_LABELS[e.category]}
                {e.archived && <span className="ml-2 rounded bg-surface-sunken px-1.5 py-0.5 text-xs text-fg-muted">Archived</span>}
              </Td>
              <Td numeric className={cn('whitespace-nowrap', e.archived ? 'line-through' : 'text-fg')}>
                {formatTaka(e.amount)}
              </Td>
              <Td className="max-w-xs truncate text-fg-muted" title={e.note ?? undefined}>
                {e.note ?? '—'}
              </Td>
              <Td className="text-fg-muted">{e.updatedByName ?? e.createdByName}</Td>
              <Td>
                <Actions expense={e} {...actions} />
              </Td>
            </Tr>
          ))}
        </TBody>
      </Table>
    </div>
  )
}

function ExpenseCards({ expenses, ...actions }: RowActions & { expenses: Expense[] }) {
  return (
    <ul className="space-y-2 md:hidden">
      {expenses.map((e) => (
        <li key={e.id} className="rounded-lg border border-border bg-surface p-3">
          <div className="flex items-start justify-between gap-2">
            <div>
              <p className="font-medium text-fg">
                {EXPENSE_CATEGORY_LABELS[e.category]}
                {e.archived && <span className="ml-2 rounded bg-surface-sunken px-1.5 py-0.5 text-xs font-normal text-fg-muted">Archived</span>}
              </p>
              <p className="text-xs tabular-nums text-fg-muted">{formatDay(e.expenseDate)}</p>
            </div>
            <p className={cn('font-semibold tabular-nums', e.archived ? 'text-fg-muted line-through' : 'text-fg')}>{formatTaka(e.amount)}</p>
          </div>
          {e.note && <p className="mt-1 text-sm text-fg-muted">{e.note}</p>}
          <Actions expense={e} {...actions} />
        </li>
      ))}
    </ul>
  )
}

