import { Link, useSearchParams } from 'react-router'
import { OrdersIcon, SearchIcon } from '../../components/icons'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { EmptyState, ErrorState } from '../../components/ui/EmptyState'
import { PageHeader } from '../../components/ui/PageHeader'
import { Pagination } from '../../components/ui/Pagination'
import { Select } from '../../components/ui/Select'
import { ListSkeleton } from '../../components/ui/Skeleton'
import { StatusPill, type PillTone } from '../../components/ui/StatusPill'
import { Table, TBody, Td, Th, THead, Tr } from '../../components/ui/Table'
import { TextField } from '../../components/ui/TextField'
import { errorMessage } from '../../lib/apiError'
import type { ShopStatus } from '../../types/platform'
import type { Plan } from '../../types/subscription'
import { formatDateTime } from '../orders/orderLabels'
import { usePlatformShops } from './queries'

const PAGE_SIZE = 20

const STATUS_OPTIONS = [
  { value: '', label: 'All statuses' },
  { value: 'ACTIVE', label: 'Active' },
  { value: 'SUSPENDED', label: 'Suspended' },
]

const PLAN_OPTIONS = [
  { value: '', label: 'All plans' },
  { value: 'FREE', label: 'Free' },
  { value: 'STARTER', label: 'Starter' },
  { value: 'PRO', label: 'Pro' },
]

const PLAN_TONES: Record<Plan, PillTone> = {
  FREE: 'neutral',
  STARTER: 'info',
  PRO: 'success',
}

export function PlatformShopsPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const status = (searchParams.get('status') ?? '') as ShopStatus | ''
  const plan = (searchParams.get('plan') ?? '') as Plan | ''
  const q = searchParams.get('q') ?? ''
  const page = Math.max(0, Number(searchParams.get('page')) || 0)

  const shopsQuery = usePlatformShops({ status, plan, q: q.trim() || undefined, page, size: PAGE_SIZE })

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

  return (
    <div className="space-y-5">
      <PageHeader title="Shops" description="Search, inspect, suspend, or change plans for any registered shop." />

      <div className="grid gap-3 sm:grid-cols-3">
        <TextField
          label="Search shop, owner email, or phone"
          placeholder="Search name, email, phone..."
          value={q}
          onChange={(e) => updateParams({ q: e.target.value })}
          leading={<SearchIcon size={15} />}
        />
        <Select
          label="Status"
          options={STATUS_OPTIONS}
          value={status}
          onChange={(e) => updateParams({ status: e.target.value })}
        />
        <Select
          label="Plan"
          options={PLAN_OPTIONS}
          value={plan}
          onChange={(e) => updateParams({ plan: e.target.value })}
        />
      </div>

      {shopsQuery.isLoading ? (
        <ListSkeleton rows={6} />
      ) : shopsQuery.isError ? (
        <ErrorState
          message={errorMessage(shopsQuery.error, 'Could not load shops.')}
          onRetry={() => void shopsQuery.refetch()}
        />
      ) : !shopsQuery.data || shopsQuery.data.content.length === 0 ? (
        <EmptyState
          icon={<OrdersIcon size={24} />}
          title="No shops match"
          text="Try clearing one of the filters or search text."
          action={
            status || plan || q ? (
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
                <Th>Shop</Th>
                <Th>Owner email</Th>
                <Th>Phone</Th>
                <Th>Status</Th>
                <Th>Plan</Th>
                <Th className="text-right">Orders (month)</Th>
                <Th>Created</Th>
              </Tr>
            </THead>
            <TBody>
              {shopsQuery.data.content.map((shop) => (
                <Tr key={shop.id}>
                  <Td className="font-medium">
                    <Link to={`/platform/shops/${shop.id}`} className="text-primary hover:underline">
                      {shop.name}
                    </Link>
                  </Td>
                  <Td className="text-fg-muted">{shop.ownerEmail ?? '—'}</Td>
                  <Td className="tabular-nums text-fg-muted">{shop.phone}</Td>
                  <Td>
                    <StatusPill tone={shop.status === 'ACTIVE' ? 'success' : 'danger'}>
                      {shop.status}
                    </StatusPill>
                  </Td>
                  <Td>
                    <StatusPill tone={PLAN_TONES[shop.plan]} dot={false}>
                      {shop.plan}
                    </StatusPill>
                  </Td>
                  <Td className="text-right tabular-nums">{shop.ordersThisMonth}</Td>
                  <Td className="whitespace-nowrap text-fg-muted">{formatDateTime(shop.createdAt)}</Td>
                </Tr>
              ))}
            </TBody>
          </Table>

          {shopsQuery.data.totalPages > 1 && (
            <div className="border-t border-border px-4 py-3">
              <Pagination
                page={shopsQuery.data.page}
                totalPages={shopsQuery.data.totalPages}
                loading={shopsQuery.isFetching}
                onPage={(nextPage) => updateParams({ page: nextPage <= 0 ? null : String(nextPage) }, false)}
              />
            </div>
          )}
        </Card>
      )}
    </div>
  )
}
