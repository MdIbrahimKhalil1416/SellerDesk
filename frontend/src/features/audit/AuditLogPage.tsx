import { useSearchParams } from 'react-router'
import { HistoryIcon, SearchIcon } from '../../components/icons'
import { Button } from '../../components/ui/Button'
import { DateRangePicker } from '../../components/ui/DateRangePicker'
import { EmptyState, ErrorState } from '../../components/ui/EmptyState'
import { PageHeader } from '../../components/ui/PageHeader'
import { Pagination } from '../../components/ui/Pagination'
import { Select } from '../../components/ui/Select'
import { ListSkeleton } from '../../components/ui/Skeleton'
import { StatusPill } from '../../components/ui/StatusPill'
import { Table, TBody, Td, Th, THead, Tr } from '../../components/ui/Table'
import { TextField } from '../../components/ui/TextField'
import { errorMessage } from '../../lib/apiError'
import type { DateRange } from '../../types/analytics'
import type { AuditLogEntry } from '../../types/audit'
import { PROFIT_PRESETS, type Preset, dhakaToday, rangeFromParams, rangeLabel } from '../analytics/analyticsRange'
import { formatDateTime } from '../orders/orderLabels'
import { useStaffList } from '../staff/queries'
import { useAuditActions, useAuditLogs } from './queries'

const PAGE_SIZE = 50

const TARGET_TYPES = [
  { value: '', label: 'All targets' },
  { value: 'ORDER', label: 'Order' },
  { value: 'PRODUCT', label: 'Product' },
  { value: 'VARIANT', label: 'Variant' },
  { value: 'STAFF', label: 'Staff' },
  { value: 'SHOP', label: 'Shop' },
  { value: 'EXPENSE', label: 'Expense' },
  { value: 'CUSTOMER', label: 'Customer' },
  { value: 'SETTLEMENT', label: 'Settlement' },
  { value: 'SHIPMENT', label: 'Shipment' },
  { value: 'SUBSCRIPTION', label: 'Subscription' },
]

/**
 * /audit-logs (SHOP_OWNER only): append-only history of important shop changes (docs/modules/AUDIT.md).
 */
export function AuditLogPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const { preset, range } = rangeFromParams(searchParams, dhakaToday(), PROFIT_PRESETS)

  const action = searchParams.get('action') ?? ''
  const actorId = searchParams.get('actorId') ?? ''
  const targetType = searchParams.get('targetType') ?? ''
  const targetId = searchParams.get('targetId') ?? ''
  const page = Math.max(0, Number(searchParams.get('page')) || 0)

  const logs = useAuditLogs({
    from: range.from,
    to: range.to,
    action: action || undefined,
    actorId: actorId || undefined,
    targetType: targetType || undefined,
    targetId: targetId.trim() || undefined,
    page,
    size: PAGE_SIZE,
  })
  const actionsQuery = useAuditActions()
  const staffQuery = useStaffList({ page: 0, size: 100 })

  const actionLabels = new Map((actionsQuery.data ?? []).map((a) => [a.action, a.label]))

  function updateParams(changes: Record<string, string | null>, resetPage = true) {
    setSearchParams(
      (current) => {
        const next = new URLSearchParams(current)
        for (const [k, v] of Object.entries(changes)) {
          if (v === null || v === '') next.delete(k)
          else next.set(k, v)
        }
        if (resetPage) next.delete('page')
        return next
      },
      { replace: true },
    )
  }

  function setRange(nextPreset: Preset, custom?: DateRange) {
    if (nextPreset === 'custom' && custom) {
      updateParams({ range: 'custom', from: custom.from, to: custom.to })
    } else {
      updateParams({ range: nextPreset, from: null, to: null })
    }
  }

  const hasFilters = Boolean(action || actorId || targetType || targetId.trim())
  const staffOptions = (staffQuery.data?.content ?? [])
    .filter((s) => s.id)
    .map((s) => ({ value: s.id, label: `${s.name} (${s.role.replace('_', ' ').toLowerCase()})` }))

  const actionOptions = (actionsQuery.data ?? []).map((a) => ({ value: a.action, label: a.label }))

  const pageData = logs.data

  return (
    <div className="space-y-5">
      <PageHeader
        title="Audit log"
        description={`${rangeLabel(range)} · Append-only record of staff, money, stock and settings changes`}
        actions={
          <DateRangePicker
            key={`${range.from}:${range.to}`}
            presets={PROFIT_PRESETS}
            preset={preset}
            range={range}
            onPreset={(p) => setRange(p)}
            onCustom={(r) => setRange('custom', r)}
          />
        }
        className="mb-0"
      />

      <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
        <Select
          label="Action"
          value={action}
          onChange={(e) => updateParams({ action: e.target.value })}
          options={[{ value: '', label: 'All actions' }, ...actionOptions]}
        />
        <Select
          label="Staff member"
          value={actorId}
          onChange={(e) => updateParams({ actorId: e.target.value })}
          options={[{ value: '', label: 'Everyone' }, ...staffOptions]}
        />
        <Select
          label="Target type"
          value={targetType}
          onChange={(e) => updateParams({ targetType: e.target.value })}
          options={TARGET_TYPES}
        />
        <TextField
          label="Target ID"
          value={targetId}
          onChange={(e) => updateParams({ targetId: e.target.value })}
          placeholder="Paste record ID"
          leading={<SearchIcon />}
        />
      </div>

      {hasFilters && (
        <div>
          <Button
            variant="ghost"
            size="sm"
            onClick={() => updateParams({ action: null, actorId: null, targetType: null, targetId: null })}
          >
            Clear filters
          </Button>
        </div>
      )}

      {logs.isPending ? (
        <ListSkeleton label="Loading audit log" />
      ) : logs.isError ? (
        <ErrorState
          message={errorMessage(logs.error, 'Could not load the audit log.')}
          onRetry={() => void logs.refetch()}
          retrying={logs.isFetching}
        />
      ) : !pageData || pageData.content.length === 0 ? (
        <EmptyState
          icon={<HistoryIcon />}
          title={hasFilters ? 'No matching audit entries' : 'No audit entries in this date range'}
          text={
            hasFilters
              ? 'Try widening your date range or clearing one of the filters.'
              : 'Actions such as cancelling orders, adjusting stock, archiving expenses and changing staff permissions appear here.'
          }
        />
      ) : (
        <div className={logs.isFetching ? 'opacity-60 transition-opacity' : undefined} aria-busy={logs.isFetching}>
          <AuditTable entries={pageData.content} actionLabels={actionLabels} />
          <AuditCards entries={pageData.content} actionLabels={actionLabels} />
          <Pagination
            page={pageData.page}
            totalPages={pageData.totalPages}
            loading={logs.isFetching}
            onPage={(p) => updateParams({ page: p === 0 ? null : String(p) }, false)}
          />
        </div>
      )}
    </div>
  )
}

function AuditTable({ entries, actionLabels }: { entries: AuditLogEntry[]; actionLabels: Map<string, string> }) {
  return (
    <div className="hidden overflow-x-auto rounded-lg border border-border bg-surface md:block">
      <Table caption="Shop audit log">
        <THead>
          <tr>
            <Th>When</Th>
            <Th>Action</Th>
            <Th>Who</Th>
            <Th>Target</Th>
            <Th>Details</Th>
          </tr>
        </THead>
        <TBody>
          {entries.map((entry) => (
            <Tr key={entry.id}>
              <Td className="whitespace-nowrap tabular-nums text-fg-muted">{formatDateTime(entry.createdAt)}</Td>
              <Td>
                <StatusPill tone="neutral">{actionLabels.get(entry.action) ?? entry.action}</StatusPill>
              </Td>
              <Td>
                <div className="font-medium text-fg">{entry.actorName}</div>
                {entry.actorRole && (
                  <div className="text-xs capitalize text-fg-subtle">{entry.actorRole.replace('_', ' ').toLowerCase()}</div>
                )}
              </Td>
              <Td className="text-xs text-fg-muted">
                <span className="font-medium text-fg">{entry.targetType}</span>
                {entry.targetId && <span className="mt-0.5 block font-mono text-[11px] text-fg-subtle">{entry.targetId}</span>}
              </Td>
              <Td className="max-w-sm">
                {entry.summary && <div className="text-fg">{entry.summary}</div>}
                <DetailsInline details={entry.details} />
              </Td>
            </Tr>
          ))}
        </TBody>
      </Table>
    </div>
  )
}

function AuditCards({ entries, actionLabels }: { entries: AuditLogEntry[]; actionLabels: Map<string, string> }) {
  return (
    <ul className="space-y-2 md:hidden">
      {entries.map((entry) => (
        <li key={entry.id} className="rounded-lg border border-border bg-surface p-3">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <StatusPill tone="neutral">{actionLabels.get(entry.action) ?? entry.action}</StatusPill>
            <span className="text-xs tabular-nums text-fg-muted">{formatDateTime(entry.createdAt)}</span>
          </div>
          <p className="mt-2 text-sm font-medium text-fg">
            {entry.actorName}
            {entry.actorRole ? ` · ${entry.actorRole.replace('_', ' ').toLowerCase()}` : ''}
          </p>
          <p className="text-xs text-fg-muted">
            {entry.targetType}
            {entry.targetId ? ` (${entry.targetId})` : ''}
          </p>
          {entry.summary && <p className="mt-1 text-sm text-fg">{entry.summary}</p>}
          <DetailsInline details={entry.details} />
        </li>
      ))}
    </ul>
  )
}

function DetailsInline({ details }: { details: Record<string, string> }) {
  const entries = Object.entries(details ?? {})
  if (entries.length === 0) return null
  return (
    <dl className="mt-1 flex flex-wrap gap-x-3 gap-y-0.5 text-xs text-fg-muted">
      {entries.map(([k, v]) => (
        <div key={k} className="flex gap-1">
          <dt className="text-fg-subtle">{k}:</dt>
          <dd className="break-all text-fg">{v}</dd>
        </div>
      ))}
    </dl>
  )
}
