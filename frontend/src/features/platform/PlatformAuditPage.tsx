import { useSearchParams } from 'react-router'
import { HistoryIcon } from '../../components/icons'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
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
import { PROFIT_PRESETS, type Preset, dhakaToday, rangeFromParams } from '../analytics/analyticsRange'
import { formatDateTime } from '../orders/orderLabels'
import { usePlatformAuditLogs } from './queries'

const PAGE_SIZE = 50

const SCOPE_OPTIONS = [
  { value: '', label: 'All scopes' },
  { value: 'PLATFORM', label: 'Platform' },
  { value: 'SHOP', label: 'Shop' },
]

export function PlatformAuditPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const { preset, range } = rangeFromParams(searchParams, dhakaToday(), PROFIT_PRESETS)

  const shopId = searchParams.get('shopId') ?? ''
  const scope = (searchParams.get('scope') ?? '') as '' | 'SHOP' | 'PLATFORM'
  const action = searchParams.get('action') ?? ''
  const page = Math.max(0, Number(searchParams.get('page')) || 0)

  const logsQuery = usePlatformAuditLogs({
    from: range.from,
    to: range.to,
    shopId: shopId.trim() || undefined,
    scope: scope || undefined,
    action: action.trim() || undefined,
    page,
    size: PAGE_SIZE,
  })

  function updateParams(changes: Record<string, string | null>, resetPage = true) {
    setSearchParams(
      (curr) => {
        const next = new URLSearchParams(curr)
        for (const [k, v] of Object.entries(changes)) {
          if (!v) next.delete(k)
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

  const hasFilters = Boolean(shopId.trim() || scope || action.trim())

  return (
    <div className="space-y-5">
      <PageHeader
        title="Platform audit log"
        description="Cross-scope immutable audit log across platform and shop actions, including client IPs."
      />

      <DateRangePicker
        preset={preset}
        range={range}
        presets={PROFIT_PRESETS}
        onPreset={(nextPreset) => setRange(nextPreset)}
        onCustom={(custom) => setRange('custom', custom)}
      />

      <div className="grid gap-3 sm:grid-cols-3">
        <Select
          label="Scope"
          options={SCOPE_OPTIONS}
          value={scope}
          onChange={(e) => updateParams({ scope: e.target.value })}
        />
        <TextField
          label="Shop ID"
          placeholder="Optional 24-char shop id"
          value={shopId}
          onChange={(e) => updateParams({ shopId: e.target.value })}
        />
        <TextField
          label="Action"
          placeholder="e.g. PLATFORM_SHOP_SUSPENDED"
          value={action}
          onChange={(e) => updateParams({ action: e.target.value })}
        />
      </div>

      {logsQuery.isLoading ? (
        <ListSkeleton rows={6} />
      ) : logsQuery.isError ? (
        <ErrorState
          message={errorMessage(logsQuery.error, 'Could not load platform audit logs.')}
          onRetry={() => void logsQuery.refetch()}
        />
      ) : !logsQuery.data || logsQuery.data.content.length === 0 ? (
        <EmptyState
          icon={<HistoryIcon size={24} />}
          title="No audit events"
          text="Try widening the date range or clearing filters."
          action={
            hasFilters ? (
              <Button variant="secondary" onClick={() => setSearchParams({})}>
                Reset filters
              </Button>
            ) : undefined
          }
        />
      ) : (
        <Card>
          <Table>
            <THead>
              <Tr>
                <Th>When</Th>
                <Th>Scope</Th>
                <Th>Action</Th>
                <Th>Actor</Th>
                <Th>Shop ID</Th>
                <Th>IP</Th>
                <Th>Summary</Th>
              </Tr>
            </THead>
            <TBody>
              {logsQuery.data.content.map((row) => (
                <Tr key={row.id}>
                  <Td className="whitespace-nowrap text-fg-muted">{formatDateTime(row.createdAt)}</Td>
                  <Td>
                    <StatusPill tone={row.scope === 'PLATFORM' ? 'info' : 'neutral'} dot={false}>
                      {row.scope}
                    </StatusPill>
                  </Td>
                  <Td className="font-mono text-xs">{row.action}</Td>
                  <Td className="text-sm">{row.actorName}</Td>
                  <Td className="font-mono text-xs text-fg-muted">{row.shopId ?? '—'}</Td>
                  <Td className="font-mono text-xs text-fg-muted">{row.ip ?? '—'}</Td>
                  <Td className="text-sm text-fg-muted">{row.summary ?? '—'}</Td>
                </Tr>
              ))}
            </TBody>
          </Table>

          {logsQuery.data.totalPages > 1 && (
            <div className="border-t border-border px-4 py-3">
              <Pagination
                page={logsQuery.data.page}
                totalPages={logsQuery.data.totalPages}
                loading={logsQuery.isFetching}
                onPage={(nextPage) => updateParams({ page: nextPage <= 0 ? null : String(nextPage) }, false)}
              />
            </div>
          )}
        </Card>
      )}
    </div>
  )
}
